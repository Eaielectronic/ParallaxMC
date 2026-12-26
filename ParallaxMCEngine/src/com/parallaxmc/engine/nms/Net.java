package com.parallaxmc.engine.nms;

import com.parallaxmc.engine.nms.compat.Packets;
import com.parallaxmc.engine.nms.compat.Attrs;
import com.parallaxmc.engine.nms.compat.Moves;
import io.netty.buffer.Unpooled;
import it.unimi.dsi.fastutil.shorts.Short2ObjectOpenHashMap;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundMapItemDataPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerRotationPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket;
import net.minecraft.network.protocol.game.VecDeltaCodec;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.SynchedEntityData.DataValue;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.monster.Shulker;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Material;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class Net {
    public static final EntityDataAccessor<Byte> FLAGS = field(Entity.class, "DATA_SHARED_FLAGS_ID");
    public static final EntityDataAccessor<Boolean> SILENT = field(Entity.class, "DATA_SILENT");
    public static final EntityDataAccessor<Boolean> NO_GRAVITY = field(Entity.class, "DATA_NO_GRAVITY");
    public static final EntityDataAccessor<Integer> INTERP_START = field(Display.class, "DATA_TRANSFORMATION_INTERPOLATION_START_DELTA_TICKS_ID");
    public static final EntityDataAccessor<Integer> INTERP_DURATION = field(Display.class, "DATA_TRANSFORMATION_INTERPOLATION_DURATION_ID");
    public static final EntityDataAccessor<Integer> POS_INTERP = Display.DATA_POS_ROT_INTERPOLATION_DURATION_ID;
    public static final EntityDataAccessor<Vector3f> TRANSLATION = field(Display.class, "DATA_TRANSLATION_ID");
    public static final EntityDataAccessor<Vector3f> SCALE = field(Display.class, "DATA_SCALE_ID");
    public static final EntityDataAccessor<Quaternionf> LEFT_ROT = field(Display.class, "DATA_LEFT_ROTATION_ID");
    public static final EntityDataAccessor<Quaternionf> RIGHT_ROT = field(Display.class, "DATA_RIGHT_ROTATION_ID");
    public static final EntityDataAccessor<Float> VIEW_RANGE = field(Display.class, "DATA_VIEW_RANGE_ID");
    public static final EntityDataAccessor<Integer> GLOW = field(Display.class, "DATA_GLOW_COLOR_OVERRIDE_ID");
    public static final EntityDataAccessor<Integer> BRIGHTNESS = field(Display.class, "DATA_BRIGHTNESS_OVERRIDE_ID");
    public static final EntityDataAccessor<BlockState> BLOCK = field(Display.BlockDisplay.class, "DATA_BLOCK_STATE_ID");
    public static final EntityDataAccessor<ItemStack> ITEM = field(Display.ItemDisplay.class, "DATA_ITEM_STACK_ID");
    public static final EntityDataAccessor<Byte> ITEM_MODE = field(Display.ItemDisplay.class, "DATA_ITEM_DISPLAY_ID");
    public static final EntityDataAccessor<Direction> ATTACH = field(Shulker.class, "DATA_ATTACH_FACE_ID");
    public static final EntityDataAccessor<Byte> PEEK = field(Shulker.class, "DATA_PEEK_ID");
    public static final EntityDataAccessor<Component> TEXT = field(Display.TextDisplay.class, "DATA_TEXT_ID");
    public static final EntityDataAccessor<Integer> LINE_WIDTH = Display.TextDisplay.DATA_LINE_WIDTH_ID;
    public static final EntityDataAccessor<Integer> TEXT_BG = Display.TextDisplay.DATA_BACKGROUND_COLOR_ID;
    public static final EntityDataAccessor<Byte> TEXT_FLAGS = field(Display.TextDisplay.class, "DATA_STYLE_FLAGS_ID");
    public static final EntityDataAccessor<ItemStack> FRAME_ITEM = field(ItemFrame.class, "DATA_ITEM");
    public static final EntityDataAccessor<Byte> BILLBOARD = field(Display.class, "DATA_BILLBOARD_RENDER_CONSTRAINTS_ID");
    public static final EntityDataAccessor<Float> HIT_WIDTH = field(Interaction.class, "DATA_WIDTH_ID");
    public static final EntityDataAccessor<Float> HIT_HEIGHT = field(Interaction.class, "DATA_HEIGHT_ID");
    public static final EntityDataAccessor<Boolean> HIT_RESPONSE = field(Interaction.class, "DATA_RESPONSE_ID");

    public static final Set<Relative> CARRY_VELOCITY = EnumSet.of(Relative.X, Relative.Y, Relative.Z, Relative.Y_ROT, Relative.X_ROT, Relative.DELTA_X, Relative.DELTA_Y, Relative.DELTA_Z);
    public static final Set<Relative> NONE = Set.of();

    private static int teleportId = Integer.MIN_VALUE + 1000;

    private Net() {
    }

    @SuppressWarnings("unchecked")
    public static <T> EntityDataAccessor<T> field(Class<?> owner, String name) {
        try {
            Field f = owner.getDeclaredField(name);
            f.setAccessible(true);
            return (EntityDataAccessor<T>) f.get(null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("accessor not found: " + owner.getSimpleName() + "." + name, e);
        }
    }

    public static ServerPlayer handle(Player p) {
        return ((CraftPlayer) p).getHandle();
    }

    public static Packet<ClientGamePacketListener> spawn(int id, EntityType<?> type, double x, double y, double z) {
        return new ClientboundAddEntityPacket(id, UUID.randomUUID(), x, y, z, 0f, 0f, type, 0, Vec3.ZERO, 0d);
    }

    public static Packet<ClientGamePacketListener> teleport(int id, double x, double y, double z) {
        return new ClientboundTeleportEntityPacket(id, new PositionMoveRotation(new Vec3(x, y, z), Vec3.ZERO, 0f, 0f), NONE, false);
    }

    public static Packet<ClientGamePacketListener> sync(int id, double x, double y, double z) {
        return Moves.sync(id, x, y, z, 0f, 0f, false);
    }

    public static Packet<ClientGamePacketListener> move(VecDeltaCodec codec, int id, Vec3 p) {
        return Moves.move(codec, id, p);
    }

    public static Packet<ClientGamePacketListener> data(int id, List<DataValue<?>> values) {
        return new ClientboundSetEntityDataPacket(id, values);
    }

    public static Packet<ClientGamePacketListener> remove(int[] ids) {
        return new ClientboundRemoveEntitiesPacket(ids);
    }

    public static Packet<ClientGamePacketListener> clearActionBar() {
        return new ClientboundSetActionBarTextPacket(Component.empty());
    }

    public static Packet<ClientGamePacketListener> passengers(int vehicle, int... riders) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer(16));
        buf.writeVarInt(vehicle);
        buf.writeVarIntArray(riders);
        try {
            return ClientboundSetPassengersPacket.STREAM_CODEC.decode(buf);
        } finally {
            buf.release();
        }
    }

    public static Packet<ClientGamePacketListener> scale(int id, double scale) {
        AttributeInstance inst = new AttributeInstance(Attributes.SCALE, a -> {
        });
        inst.setBaseValue(scale);
        return new ClientboundUpdateAttributesPacket(id, List.of(inst));
    }

    public static Meta blockDisplay(BlockState state, Vector3f translation, Quaternionf rot, int interp, float viewRange) {
        return blockDisplay(state, translation, rot, new Vector3f(1.0f, 1.0f, 1.0f), interp, viewRange);
    }

    private static final BlockState WATER_LOOK = ((CraftBlockData) Material.LIGHT_BLUE_STAINED_GLASS.createBlockData()).getState();
    private static final BlockState LAVA_LOOK = ((CraftBlockData) Material.MAGMA_BLOCK.createBlockData()).getState();

    public static BlockState look(BlockState state) {
        if (state.getBlock() instanceof LiquidBlock) {
            return state.getFluidState().getType().isSame(Fluids.LAVA) ? LAVA_LOOK : WATER_LOOK;
        }
        return state;
    }

    public static Meta blockDisplay(BlockState state, Vector3f translation, Quaternionf rot, Vector3f scale, int interp, float viewRange) {
        Meta v = new Meta();
        v.add(DataValue.create(BLOCK, look(state)));
        v.add(DataValue.create(TRANSLATION, translation));
        v.add(DataValue.create(LEFT_ROT, new Quaternionf(rot)));
        v.add(DataValue.create(SCALE, new Vector3f(scale)));
        v.add(DataValue.create(INTERP_DURATION, interp));
        v.add(DataValue.create(POS_INTERP, interp));
        v.add(DataValue.create(VIEW_RANGE, viewRange));
        return v;
    }

    public static Meta part(BlockState state, ItemStack item, Vector3f translation, Quaternionf rot, Vector3f scale, int interp, float viewRange, Quaternionf right) {
        Meta v = part(state, item, translation, rot, scale, interp, viewRange);
        if (right != null && (right.x != 0 || right.y != 0 || right.z != 0)) {
            v.add(DataValue.create(RIGHT_ROT, new Quaternionf(right)));
        }
        return v;
    }

    public static Meta part(BlockState state, ItemStack item, Vector3f translation, Quaternionf rot, Vector3f scale, int interp, float viewRange) {
        Meta v = new Meta();
        if (item != null) {
            v.add(DataValue.create(ITEM, item));
            v.add(DataValue.create(ITEM_MODE, (byte) 0));
        } else {
            v.add(DataValue.create(BLOCK, state));
        }
        v.add(DataValue.create(TRANSLATION, translation));
        v.add(DataValue.create(LEFT_ROT, new Quaternionf(rot)));
        v.add(DataValue.create(SCALE, scale));
        v.add(DataValue.create(INTERP_DURATION, interp));
        v.add(DataValue.create(POS_INTERP, interp));
        v.add(DataValue.create(VIEW_RANGE, viewRange));
        return v;
    }

    public static Meta rotationScaled(Vector3f translation, Quaternionf rot, Vector3f scale) {
        Meta v = new Meta();
        v.add(DataValue.create(TRANSLATION, translation));
        v.add(DataValue.create(LEFT_ROT, new Quaternionf(rot)));
        v.add(DataValue.create(SCALE, scale));
        v.add(DataValue.create(INTERP_START, 0));
        return v;
    }

    public static Meta rotation(Vector3f translation, Quaternionf rot) {
        Meta v = new Meta();
        v.add(DataValue.create(TRANSLATION, translation));
        v.add(DataValue.create(LEFT_ROT, new Quaternionf(rot)));
        v.add(DataValue.create(INTERP_START, 0));
        return v;
    }

    public static Meta rotation(Vector3f translation, Quaternionf rot, int ticks) {
        Meta v = new Meta();
        if (ticks >= 0) {
            v.add(DataValue.create(INTERP_DURATION, ticks));
        }
        v.add(DataValue.create(TRANSLATION, translation));
        v.add(DataValue.create(LEFT_ROT, new Quaternionf(rot)));
        v.add(DataValue.create(INTERP_START, 0));
        return v;
    }

    public static Meta root(int ticks) {
        Meta v = new Meta();
        v.add(DataValue.create(POS_INTERP, ticks));
        return v;
    }

    public static Meta interpolation(int ticks) {
        Meta v = new Meta();
        v.add(DataValue.create(INTERP_DURATION, ticks));
        v.add(DataValue.create(POS_INTERP, ticks));
        return v;
    }

    public static Meta shulker() {
        Meta v = new Meta();
        v.add(DataValue.create(FLAGS, (byte) 0x20));
        v.add(DataValue.create(SILENT, true));
        v.add(DataValue.create(NO_GRAVITY, true));
        v.add(DataValue.create(ATTACH, Direction.DOWN));
        v.add(DataValue.create(PEEK, (byte) 0));
        return v;
    }

    public static Packet<ClientGamePacketListener> carry(double dx, double dy, double dz, double ax, double az, float dyaw) {
        int id = teleportId++;
        if (teleportId > Integer.MIN_VALUE + 2_000_000_000) {
            teleportId = Integer.MIN_VALUE + 1000;
        }
        return new ClientboundPlayerPositionPacket(id, new PositionMoveRotation(new Vec3(dx, dy, dz), new Vec3(ax, 0, az), dyaw, 0f), CARRY_VELOCITY);
    }

    private static final Holder<SoundEvent> SILENT_SOUND = Holder.direct(SoundEvents.EMPTY);

    public static Packet<ClientGamePacketListener> push(double x, double z, double vx, double vy, double vz) {
        return Packets.explode(new Vec3(x, -120000.0, z), new Vec3(vx, vy, vz), ParticleTypes.BUBBLE, SILENT_SOUND);
    }

    public static Packet<ClientGamePacketListener> turn(float dyaw) {
        return new ClientboundPlayerRotationPacket(dyaw, true, 0f, true);
    }

    public static Packet<ClientGamePacketListener> shift(double dx, double dy, double dz, float dyaw) {
        int id = teleportId++;
        if (teleportId > Integer.MIN_VALUE + 2_000_000_000) {
            teleportId = Integer.MIN_VALUE + 1000;
        }
        return new ClientboundPlayerPositionPacket(id, new PositionMoveRotation(new Vec3(dx, dy, dz), Vec3.ZERO, dyaw, 0f), CARRY_VELOCITY);
    }

    public static final Set<Relative> ABS_Y = EnumSet.of(Relative.X, Relative.Z, Relative.Y_ROT, Relative.X_ROT, Relative.DELTA_X, Relative.DELTA_Z);

    public static Packet<ClientGamePacketListener> placeY(double dx, double y, double dz, float dyaw, double vy) {
        int id = teleportId++;
        if (teleportId > Integer.MIN_VALUE + 2_000_000_000) {
            teleportId = Integer.MIN_VALUE + 1000;
        }
        return new ClientboundPlayerPositionPacket(id, new PositionMoveRotation(new Vec3(dx, y, dz), new Vec3(0, vy, 0), dyaw, 0f), ABS_Y);
    }

    private static final VarHandle AWAITING = listenerField("awaitingPositionFromClient", Vec3.class);
    private static final VarHandle JUST_TELEPORTED = listenerField("justTeleported", boolean.class);

    private static VarHandle listenerField(String name, Class<?> type) {
        try {
            return MethodHandles.privateLookupIn(ServerGamePacketListenerImpl.class, MethodHandles.lookup()).findVarHandle(ServerGamePacketListenerImpl.class, name, type);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException(ex);
        }
    }

    public static boolean awaitingConfirmation(ServerPlayer sp) {
        return sp.connection != null && AWAITING.get(sp.connection) != null;
    }

    public static void setback(ServerPlayer sp, double[] at, double[] speed) {
        sp.fallDistance = 0;
        sp.connection.internalTeleport(new PositionMoveRotation(new Vec3(at[0], at[1], at[2]), new Vec3(speed[0], speed[1], speed[2]), 0f, 0f), KEEP_LOOK);
        sp.setDeltaMovement(Vec3.ZERO);
        JUST_TELEPORTED.set(sp.connection, false);
    }

    public static final Set<Relative> KEEP_LOOK = EnumSet.of(Relative.Y_ROT, Relative.X_ROT);

    public static Packet<ClientGamePacketListener> placeAt(double x, double y, double z) {
        int id = teleportId++;
        if (teleportId > Integer.MIN_VALUE + 2_000_000_000) {
            teleportId = Integer.MIN_VALUE + 1000;
        }
        return new ClientboundPlayerPositionPacket(id, new PositionMoveRotation(new Vec3(x, y, z), Vec3.ZERO, 0f, 0f), KEEP_LOOK);
    }

    public static Packet<ClientGamePacketListener> gravity(int id, double g) {
        AttributeInstance inst = new AttributeInstance(Attributes.GRAVITY, a -> {
        });
        inst.setBaseValue(g);
        return new ClientboundUpdateAttributesPacket(id, List.of(inst));
    }

    public static Packet<ClientGamePacketListener> slide(int id, double friction, double air) {
        List<AttributeInstance> list = new ArrayList<>(2);
        if (Attrs.FRICTION != null) {
            AttributeInstance f = new AttributeInstance(Attrs.FRICTION, a -> {
            });
            f.setBaseValue(friction);
            list.add(f);
        }
        if (Attrs.AIR_DRAG != null) {
            AttributeInstance d = new AttributeInstance(Attrs.AIR_DRAG, a -> {
            });
            d.setBaseValue(air);
            list.add(d);
        }
        return list.isEmpty() ? null : new ClientboundUpdateAttributesPacket(id, list);
    }

    public static BiPredicate<ServerLevel, Long> phantom;

    public static BlockState real(ServerLevel level, BlockPos bp) {
        if (phantom != null && phantom.test(level, bp.asLong())) {
            return Blocks.AIR.defaultBlockState();
        }
        return level.getBlockState(bp);
    }

    public static void blocks(long[] pos, BlockState[] states, ServerLevel level, List<Packet<? super ClientGamePacketListener>> out) {
        Map<Long, Short2ObjectOpenHashMap<BlockState>> bySection = new HashMap<>();
        for (int i = 0; i < pos.length; i++) {
            BlockPos bp = BlockPos.of(pos[i]);
            BlockState st = states != null ? states[i] : real(level, bp);
            bySection.computeIfAbsent(SectionPos.of(bp).asLong(), k -> new Short2ObjectOpenHashMap<>())
                .put(SectionPos.sectionRelativePos(bp), st);
        }
        for (Map.Entry<Long, Short2ObjectOpenHashMap<BlockState>> e : bySection.entrySet()) {
            out.add(new ClientboundSectionBlocksUpdatePacket(SectionPos.of(e.getKey()), e.getValue()));
        }
    }

    public static Packet<ClientGamePacketListener> block(BlockPos pos, BlockState state) {
        return new ClientboundBlockUpdatePacket(pos, state);
    }

    public static void send(ServerPlayer sp, List<Packet<? super ClientGamePacketListener>> list) {
        int n = list.size();
        if (n == 0) {
            return;
        }
        if (n == 1) {
            sp.connection.send(list.get(0));
            return;
        }
        for (int i = 0; i < n; i += 4000) {
            List<Packet<? super ClientGamePacketListener>> part = list.subList(i, Math.min(n, i + 4000));
            sp.connection.send(new ClientboundBundlePacket(new ArrayList<>(part)));
        }
    }

    public static Component text(String s) {
        return Component.literal(s);
    }

    public static Packet<ClientGamePacketListener> blockUpdate(BlockGetter level, BlockPos pos) {
        return new ClientboundBlockUpdatePacket(level, pos);
    }

    public static Packet<ClientGamePacketListener> blockEvent(BlockPos pos, Block block, int a, int b) {
        return new ClientboundBlockEventPacket(pos, block, a, b);
    }

    public static Packet<ClientGamePacketListener> spawnWith(int id, EntityType<?> type, double x, double y, double z, int data) {
        return new ClientboundAddEntityPacket(id, UUID.randomUUID(), x, y, z, 0f, 0f, type, data, Vec3.ZERO, 0d);
    }

    public static Packet<ClientGamePacketListener> map(int id, int size, byte[] pixels) {
        return new ClientboundMapItemDataPacket(new MapId(id), (byte) 0, true, Optional.empty(),
            Optional.of(new MapItemSavedData.MapPatch(0, 0, size, size, pixels)));
    }

    public static VarHandle aboveGroundCounter() throws ReflectiveOperationException {
        return MethodHandles.privateLookupIn(ServerGamePacketListenerImpl.class, MethodHandles.lookup())
            .findVarHandle(ServerGamePacketListenerImpl.class, "aboveGroundTickCount", int.class);
    }

    public static Packet<ClientGamePacketListener> blockEntityData(BlockEntity be, CompoundTag tag) {
        return ClientboundBlockEntityDataPacket.create(be, (b, ra) -> tag);
    }

    public static Packet<ClientGamePacketListener> openSign(BlockPos pos, Object slot) {
        return Packets.openSign(pos, slot);
    }
}
