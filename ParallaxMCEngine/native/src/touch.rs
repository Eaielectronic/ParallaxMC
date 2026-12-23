use std::cell::RefCell;
use std::collections::hash_map::Entry;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::{Arc, LazyLock, OnceLock, PoisonError, RwLock};

use rapier3d::glamx::{IVec3, Vec3};
use rapier3d::parry::bounding_volume::{Aabb, BoundingVolume};
use rapier3d::parry::query::details::{NormalConstraints, ShapeCastOptions};
use rapier3d::parry::query::{
    ClosestPoints, Contact, ContactManifold, ContactManifoldsWorkspace, DefaultQueryDispatcher, NonlinearRigidMotion, PersistentQueryDispatcher, PointQuery, QueryDispatcher,
    ShapeCastHit, ShapeDistance, ShapeIntersection, TypedWorkspaceData, Unsupported, WorkspaceData,
};
use rapier3d::parry::shape::{AxisMask, Cuboid, Shape, SupportMap, VoxelData, VoxelType, Voxels};
use rapier3d::prelude::{Pose, SharedShape};

use crate::fast::FastMap;

const SCAN: usize = 24;
const SWEEP: usize = 1024;
const TOLERANCE: f32 = 1.0e-2;

#[derive(Clone)]
struct Tracked {
    manifold: usize,
    kept: u32,
    turn: bool,
}

#[derive(Clone, Default)]
struct Memory {
    turn: bool,
    tracked: FastMap<[u32; 4], Tracked>,
}

impl WorkspaceData for Memory {
    fn as_typed_workspace_data(&self) -> TypedWorkspaceData<'_> {
        TypedWorkspaceData::Custom
    }

    fn clone_dyn(&self) -> Box<dyn WorkspaceData> {
        Box::new(self.clone())
    }
}

struct Cell {
    at: IVec3,
    center: Vec3,
    corner: bool,
    edge: bool,
    id: u32,
    range: [IVec3; 2],
    key: [u32; 2],
}

impl Cell {
    fn sharp(&self) -> bool {
        self.corner || self.edge
    }

    fn inside(&self, [low, high]: [IVec3; 2]) -> bool {
        self.at.cmpge(low).all() && self.at.cmplt(high).all()
    }
}

struct Skin {
    cells: Vec<Cell>,
    slots: Vec<u32>,
    low: IVec3,
    size: IVec3,
}

struct Known {
    shape: SharedShape,
    skin: OnceLock<Arc<Skin>>,
}

static KNOWN: LazyLock<RwLock<FastMap<usize, Known>>> = LazyLock::new(RwLock::default);
static SWEEP_AT: AtomicUsize = AtomicUsize::new(SWEEP);

fn address(v: &Voxels) -> usize {
    std::ptr::from_ref(v) as usize
}

pub fn voxels(coords: &[IVec3]) -> SharedShape {
    let shape = SharedShape::voxels(Vec3::ONE, coords);
    if let Some(v) = shape.as_voxels() {
        let mut known = KNOWN.write().unwrap_or_else(PoisonError::into_inner);
        if known.len() >= SWEEP_AT.load(Ordering::Relaxed) {
            known.retain(|_, k| Arc::strong_count(&k.shape.0) > 1);
            SWEEP_AT.store(known.len() * 2 + SWEEP, Ordering::Relaxed);
        }
        known.insert(address(v), Known { shape: shape.clone(), skin: OnceLock::new() });
    }
    shape
}

impl Skin {
    fn of(voxels: &Voxels) -> Arc<Skin> {
        let known = KNOWN.read().unwrap_or_else(PoisonError::into_inner);
        match known.get(&address(voxels)) {
            Some(k) => k.skin.get_or_init(|| Arc::new(Skin::new(voxels))).clone(),
            None => Arc::new(Skin::new(voxels)),
        }
    }

    fn new(voxels: &Voxels) -> Skin {
        let [low, high] = voxels.domain();
        let far = [low - IVec3::ONE, high];
        let mut skin = Skin { cells: Vec::new(), slots: Vec::new(), low, size: high - low };
        for v in voxels.voxels() {
            let kind = v.state.voxel_type();
            if matches!(kind, VoxelType::Vertex | VoxelType::Edge | VoxelType::Face) {
                skin.cells.push(cell(&v, kind, far));
            }
        }
        if skin.cells.len() > SCAN {
            skin.slots.resize((skin.size.x * skin.size.y * skin.size.z) as usize, u32::MAX);
            for (i, c) in skin.cells.iter().enumerate() {
                let l = c.at - low;
                skin.slots[((l.x * skin.size.y + l.y) * skin.size.z + l.z) as usize] = i as u32;
            }
        }
        skin
    }

    fn within(&self, [low, high]: [IVec3; 2], out: &mut Vec<u32>) {
        out.clear();
        let (a, b) = ((low - self.low).max(IVec3::ZERO), (high - self.low).min(self.size));
        if a.cmpge(b).any() {
            return;
        }
        let span = b - a;
        if self.slots.is_empty() || self.cells.len() <= (span.x * span.y * span.z) as usize {
            for (i, c) in self.cells.iter().enumerate() {
                if c.inside([low, high]) {
                    out.push(i as u32);
                }
            }
            return;
        }
        for x in a.x..b.x {
            for y in a.y..b.y {
                let row = ((x * self.size.y + y) * self.size.z) as usize;
                out.extend(self.slots[row + a.z as usize..row + b.z as usize].iter().filter(|i| **i != u32::MAX));
            }
        }
        out.sort_unstable();
    }
}

fn cell(v: &VoxelData, kind: VoxelType, [low, high]: [IVec3; 2]) -> Cell {
    let (at, free) = (v.grid_coords, v.state.free_faces());
    let pick = |axis: AxisMask, own: i32, far: i32| if free.contains(axis) { own } else { far };
    let near = IVec3::new(pick(AxisMask::X_NEG, at.x, low.x), pick(AxisMask::Y_NEG, at.y, low.y), pick(AxisMask::Z_NEG, at.z, low.z));
    let far = IVec3::new(pick(AxisMask::X_POS, at.x, high.x), pick(AxisMask::Y_POS, at.y, high.y), pick(AxisMask::Z_POS, at.z, high.z));
    let counts = high - low;
    let key = |c: IVec3| {
        let l = c - low;
        (l.x + l.y * counts.x + l.z * counts.x * counts.y) as u32
    };
    Cell { at, center: v.center, corner: kind == VoxelType::Vertex, edge: kind == VoxelType::Edge, id: v.linear_id.flat_id() as u32, range: [near, far], key: [key(near), key(far)] }
}

struct Side<'a> {
    voxels: &'a Voxels,
    skin: Arc<Skin>,
    radius: Vec3,
}

impl<'a> Side<'a> {
    fn new(voxels: &'a Voxels) -> Self {
        Side { voxels, skin: Skin::of(voxels), radius: voxels.voxel_size() / 2.0 }
    }

    fn stretched(&self, c: &Cell, domain: &Aabb) -> (Vec3, Cuboid) {
        let mut low = self.voxels.voxel_center(c.range[0]);
        let mut high = self.voxels.voxel_center(c.range[1]);
        for k in 0..3 {
            if c.range[0][k] != c.at[k] {
                low[k] = low[k].max(domain.mins[k]);
            }
            if c.range[1][k] != c.at[k] {
                high[k] = high[k].min(domain.maxs[k]);
            }
        }
        (low.midpoint(high), Cuboid::new((high - low) / 2.0 + self.radius))
    }
}

#[derive(Default)]
struct Scratch {
    outer: Vec<u32>,
    inner: Vec<u32>,
}

thread_local! {
    static SCRATCH: RefCell<Scratch> = RefCell::default();
}

fn floor(v: Vec3) -> IVec3 {
    let i = v.as_ivec3();
    i - IVec3::from(v.cmplt(i.as_vec3()))
}

fn ceil(v: Vec3) -> IVec3 {
    let i = v.as_ivec3();
    i + IVec3::from(v.cmpgt(i.as_vec3()))
}

fn meets(a: &Cell, b: &Cell) -> bool {
    a.corner || b.corner || a.edge && b.edge
}

struct Pair<'a> {
    pos12: Pose,
    a: Side<'a>,
    b: Side<'a>,
    domain_a: Aabb,
    domain_b: Aabb,
    prediction: f32,
}

impl Pair<'_> {
    fn hit<M: Default + Clone + Send + Sync, C: Default + Copy + Send + Sync>(&self, a: &Cell, b: &Cell, memory: &mut Memory, old: &mut [ContactManifold<M, C>], manifolds: &mut Vec<ContactManifold<M, C>>) {
        let turn = memory.turn;
        let next = manifolds.len();
        let tracked = match memory.tracked.entry([a.key[0], a.key[1], b.key[0], b.key[1]]) {
            Entry::Occupied(e) => {
                let t = e.into_mut();
                if t.turn != turn {
                    manifolds.push(old[t.manifold].take());
                    *t = Tracked { manifold: next, kept: 0, turn };
                }
                t
            }
            Entry::Vacant(e) => {
                manifolds.push(ContactManifold::with_data(a.id, b.id, M::default()));
                e.insert(Tracked { manifold: next, kept: 0, turn })
            }
        };
        let manifold = &mut manifolds[tracked.manifold];
        if tracked.manifold == next {
            self.refresh(a, b, manifold);
        }
        if manifold.points.is_empty() {
            return;
        }
        let n = manifold.local_n1;
        let (pos1, pos2) = (manifold.subshape_pos1().copied().unwrap_or_default(), manifold.subshape_pos2().copied().unwrap_or_default());
        let (block1, block2) = (Cuboid::new(self.a.radius + Vec3::splat(TOLERANCE)), Cuboid::new(self.b.radius + Vec3::splat(TOLERANCE)));
        let mut depth = None;
        for (i, p) in manifold.points.iter().enumerate() {
            if tracked.kept & (1 << i) != 0 {
                continue;
            }
            if p.dist < 0.0 {
                let facing = *depth.get_or_insert_with(|| {
                    let s1 = Cuboid::new(self.a.radius).local_support_point(-n) + a.center;
                    let s2 = Cuboid::new(self.b.radius).support_point(&(self.pos12 * Pose::from_translation(b.center)), n);
                    (s2 - s1).dot(-n)
                });
                if facing >= p.dist {
                    continue;
                }
            }
            if block1.contains_local_point(pos1 * p.local_p1 - a.center) && block2.contains_local_point(pos2 * p.local_p2 - b.center) {
                tracked.kept |= 1 << i;
            }
        }
    }

    fn refresh<M: Default + Clone + Send + Sync, C: Default + Copy + Send + Sync>(&self, a: &Cell, b: &Cell, manifold: &mut ContactManifold<M, C>) {
        let (center1, cube1) = self.a.stretched(a, &self.domain_a);
        let (center2, cube2) = self.b.stretched(b, &self.domain_b);
        let pos12 = Pose::from_translation(-center1) * self.pos12 * Pose::from_translation(center2);
        let moved1 = center1 - manifold.subshape_pos1().map(|p| p.translation).unwrap_or_default();
        let moved2 = center2 - manifold.subshape_pos2().map(|p| p.translation).unwrap_or_default();
        for p in &mut manifold.points {
            p.local_p1 -= moved1;
            p.local_p2 -= moved2;
        }
        manifold.set_subshape_pos1(Some(Pose::from_translation(center1)));
        manifold.set_subshape_pos2(Some(Pose::from_translation(center2)));
        let _ = DefaultQueryDispatcher.contact_manifold_convex_convex(&pos12, &cube1, &cube2, None, None, self.prediction, manifold);
    }
}

fn voxels_voxels<M: Default + Clone + Send + Sync, C: Default + Copy + Send + Sync>(
    pos12: &Pose,
    one: &Voxels,
    two: &Voxels,
    prediction: f32,
    manifolds: &mut Vec<ContactManifold<M, C>>,
    workspace: &mut Option<ContactManifoldsWorkspace>,
) {
    if workspace.as_ref().is_none_or(|w| w.0.downcast_ref::<Memory>().is_none()) {
        *workspace = Some(ContactManifoldsWorkspace(Box::new(Memory::default())));
    }
    let Some(memory) = workspace.as_mut().and_then(|w| w.0.downcast_mut::<Memory>()) else {
        return;
    };
    memory.turn = !memory.turn;
    let turn = memory.turn;
    let mut old = std::mem::take(manifolds);
    let box1 = one.local_aabb().loosened(prediction / 2.0);
    let box2 = two.local_aabb().loosened(prediction / 2.0);
    let Some((shared1, shared2)) = box1.aligned_intersections(pos12, &box2) else {
        memory.tracked.clear();
        return;
    };
    let pos21 = pos12.inverse();
    let (a, b) = (Side::new(one), Side::new(two));
    let margin = (a.radius + b.radius) * 10.0;
    let clipped = |full: Aabb, other: &Aabb| full.intersection(&other.add_half_extents(margin)).unwrap_or(full);
    let domain_a = clipped(two.compute_aabb(pos12).add_half_extents(margin), &box1);
    let domain_b = clipped(one.compute_aabb(&pos21).add_half_extents(margin), &box2);
    let pair = Pair { pos12: *pos12, a, b, domain_a, domain_b, prediction };
    SCRATCH.with_borrow_mut(|Scratch { outer, inner }| {
        for flipped in [false, true] {
            let (near, far, shared, across) = if flipped { (&pair.b, &pair.a, &shared2, pos12) } else { (&pair.a, &pair.b, &shared1, &pos21) };
            let grown = Cuboid::new(near.radius + Vec3::splat(prediction)).compute_aabb(&Pose::from_parts(Vec3::ZERO, across.rotation)).maxs;
            near.skin.within([floor(shared.mins), ceil(shared.maxs)], outer);
            for i in outer.iter() {
                let c = &near.skin.cells[*i as usize];
                if !c.sharp() {
                    continue;
                }
                let center = *across * c.center;
                far.skin.within([floor(center - grown), ceil(center + grown)], inner);
                for k in inner.iter() {
                    let d = &far.skin.cells[*k as usize];
                    if meets(c, d) {
                        let (x, y) = if flipped { (d, c) } else { (c, d) };
                        pair.hit(x, y, memory, &mut old, manifolds);
                    }
                }
            }
        }
    });
    memory.tracked.retain(|_, t| {
        if t.turn != turn {
            return false;
        }
        let mut k = 0;
        manifolds[t.manifold].points.retain(|_| {
            k += 1;
            t.kept & (1 << (k - 1)) != 0
        });
        true
    });
}

pub struct Touch;

impl QueryDispatcher for Touch {
    fn intersection_test(&self, pos12: &Pose, a: &dyn Shape, b: &dyn Shape) -> Result<ShapeIntersection, Unsupported> {
        DefaultQueryDispatcher.intersection_test(pos12, a, b)
    }

    fn distance(&self, pos12: &Pose, a: &dyn Shape, b: &dyn Shape) -> Result<ShapeDistance, Unsupported> {
        DefaultQueryDispatcher.distance(pos12, a, b)
    }

    fn contact(&self, pos12: &Pose, a: &dyn Shape, b: &dyn Shape, prediction: f32) -> Result<Option<Contact>, Unsupported> {
        DefaultQueryDispatcher.contact(pos12, a, b, prediction)
    }

    fn closest_points(&self, pos12: &Pose, a: &dyn Shape, b: &dyn Shape, max: f32) -> Result<ClosestPoints, Unsupported> {
        DefaultQueryDispatcher.closest_points(pos12, a, b, max)
    }

    fn cast_shapes(&self, pos12: &Pose, vel12: Vec3, a: &dyn Shape, b: &dyn Shape, options: ShapeCastOptions) -> Result<Option<ShapeCastHit>, Unsupported> {
        DefaultQueryDispatcher.cast_shapes(pos12, vel12, a, b, options)
    }

    fn cast_shapes_nonlinear(&self, m1: &NonlinearRigidMotion, a: &dyn Shape, m2: &NonlinearRigidMotion, b: &dyn Shape, start: f32, end: f32, stop: bool) -> Result<Option<ShapeCastHit>, Unsupported> {
        DefaultQueryDispatcher.cast_shapes_nonlinear(m1, a, m2, b, start, end, stop)
    }
}

impl<M: Default + Clone + Send + Sync, C: Default + Copy + Send + Sync> PersistentQueryDispatcher<M, C> for Touch {
    fn contact_manifolds(&self, pos12: &Pose, a: &dyn Shape, b: &dyn Shape, prediction: f32, manifolds: &mut Vec<ContactManifold<M, C>>, workspace: &mut Option<ContactManifoldsWorkspace>) -> Result<(), Unsupported> {
        if let (Some(one), Some(two)) = (a.as_voxels(), b.as_voxels()) {
            voxels_voxels(pos12, one, two, prediction, manifolds, workspace);
            return Ok(());
        }
        DefaultQueryDispatcher.contact_manifolds(pos12, a, b, prediction, manifolds, workspace)
    }

    fn contact_manifold_convex_convex(&self, pos12: &Pose, a: &dyn Shape, b: &dyn Shape, n1: Option<&dyn NormalConstraints>, n2: Option<&dyn NormalConstraints>, prediction: f32, manifold: &mut ContactManifold<M, C>) -> Result<(), Unsupported> {
        DefaultQueryDispatcher.contact_manifold_convex_convex(pos12, a, b, n1, n2, prediction, manifold)
    }
}
