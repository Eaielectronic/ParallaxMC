use std::sync::OnceLock;

use rapier3d::glamx::{IVec3, Vec3};
use rapier3d::parry::bounding_volume::{Aabb, BoundingSphere};
use rapier3d::parry::mass_properties::MassProperties;
use rapier3d::parry::query::{PointProjection, PointQuery, Ray, RayCast, RayIntersection};
use rapier3d::parry::shape::{FeatureId, Shape, ShapeType, TypedShape, Voxels};
use rapier3d::prelude::SharedShape;

use crate::touch::Skin;

#[derive(Clone)]
pub struct Blocks {
    pub voxels: Voxels,
    bounds: Aabb,
    skin: OnceLock<Skin>,
}

impl Blocks {
    pub fn new(coords: &[IVec3]) -> Blocks {
        let low = coords.iter().copied().reduce(IVec3::min).unwrap_or_default();
        let high = coords.iter().copied().reduce(IVec3::max).map_or(low, |h| h + IVec3::ONE);
        Blocks { voxels: Voxels::new(Vec3::ONE, coords), bounds: Aabb::new(low.as_vec3(), high.as_vec3()), skin: OnceLock::new() }
    }

    pub fn shared(coords: &[IVec3]) -> SharedShape {
        SharedShape::new(Blocks::new(coords))
    }

    pub fn of(shape: &dyn Shape) -> Option<&Blocks> {
        shape.as_shape()
    }

    pub(crate) fn skin(&self) -> &Skin {
        self.skin.get_or_init(|| Skin::new(&self.voxels))
    }
}

pub fn plain(shape: &dyn Shape) -> &dyn Shape {
    Blocks::of(shape).map_or(shape, |b| &b.voxels)
}

impl RayCast for Blocks {
    fn cast_local_ray_and_get_normal(&self, ray: &Ray, reach: f32, solid: bool) -> Option<RayIntersection> {
        self.voxels.cast_local_ray_and_get_normal(ray, reach, solid)
    }
}

impl PointQuery for Blocks {
    fn project_local_point(&self, at: Vec3, solid: bool) -> PointProjection {
        self.voxels.project_local_point(at, solid)
    }

    fn project_local_point_and_get_feature(&self, at: Vec3) -> (PointProjection, FeatureId) {
        self.voxels.project_local_point_and_get_feature(at)
    }
}

impl Shape for Blocks {
    fn compute_local_aabb(&self) -> Aabb {
        self.bounds
    }

    fn compute_local_bounding_sphere(&self) -> BoundingSphere {
        self.bounds.bounding_sphere()
    }

    fn clone_dyn(&self) -> Box<dyn Shape> {
        Box::new(self.clone())
    }

    fn scale_dyn(&self, scale: Vec3, parts: u32) -> Option<Box<dyn Shape>> {
        self.voxels.scale_dyn(scale, parts)
    }

    fn mass_properties(&self, density: f32) -> MassProperties {
        self.voxels.mass_properties(density)
    }

    fn shape_type(&self) -> ShapeType {
        ShapeType::Voxels
    }

    fn as_typed_shape(&self) -> TypedShape<'_> {
        TypedShape::Voxels(&self.voxels)
    }

    fn ccd_thickness(&self) -> f32 {
        self.voxels.ccd_thickness()
    }

    fn ccd_angular_thickness(&self) -> f32 {
        self.voxels.ccd_angular_thickness()
    }
}
