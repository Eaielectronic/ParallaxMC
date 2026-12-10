package com.terralith.rustdiag;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

public final class Screens {
    private static String last = "";
    private static boolean attacking;
    private static int attackTicks;
    private static int settle;

    private Screens() {
    }

    public static boolean command(Minecraft mc, String script) {
        String s = script.trim();
        if (mc.player == null) {
            return false;
        }
        if (s.startsWith("click ")) {
            String[] a = s.split("\\s+");
            int slot = Integer.parseInt(a[1]);
            int button = a.length > 2 && a[2].equals("right") ? 1 : 0;
            ContainerInput input = a.length > 2 && a[2].equals("shift") ? ContainerInput.QUICK_MOVE : ContainerInput.PICKUP;
            if (mc.gui.screen() instanceof AbstractContainerScreen<?> cs) {
                mc.gameMode.handleContainerInput(cs.getMenu().containerId, slot, button, input, mc.player);
                System.out.println("rustdiag CLICK " + slot + " " + input + " " + button);
            } else {
                System.out.println("rustdiag CLICK aucun menu ouvert");
            }
            return true;
        }
        if (s.equals("respawn")) {
            mc.player.respawn();
            mc.gui.setScreen(null);
            return true;
        }
        if (s.equals("rdiag on") || s.equals("rdiag off")) {
            Diag.local(s.endsWith("on"));
            System.out.println("rustdiag RDIAG " + Diag.local());
            return true;
        }
        if (s.equals("close")) {
            mc.player.closeContainer();
            System.out.println("rustdiag CLOSE");
            return true;
        }
        if (s.equals("shiftswap")) {
            mc.player.connection.send(new ServerboundPlayerInputPacket(new Input(false, false, false, false, false, true, false)));
            mc.player.connection.send(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ZERO, Direction.DOWN));
            mc.player.connection.send(new ServerboundPlayerInputPacket(new Input(false, false, false, false, false, false, false)));
            System.out.println("rustdiag SHIFTSWAP");
            return true;
        }
        if (s.equals("swap")) {
            mc.player.connection.send(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ZERO, Direction.DOWN));
            System.out.println("rustdiag SWAP");
            return true;
        }
        if (s.equals("drop")) {
            mc.player.connection.send(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.DROP_ITEM, BlockPos.ZERO, Direction.DOWN));
            System.out.println("rustdiag DROP");
            return true;
        }
        if (s.startsWith("cmd ")) {
            mc.player.connection.sendCommand(s.substring(4).trim());
            System.out.println("rustdiag CMD " + s.substring(4).trim());
            return true;
        }
        if (s.startsWith("hud ")) {
            boolean show = s.endsWith("on");
            if (mc.gui.hud.isHidden() == show) {
                mc.gui.hud.toggle();
            }
            System.out.println("rustdiag HUD " + show);
            return true;
        }
        if (s.startsWith("hitboxes ")) {
            boolean on = s.endsWith("on");
            mc.debugEntries.setStatus(net.minecraft.client.gui.components.debug.DebugScreenEntries.ENTITY_HITBOXES, on ? net.minecraft.client.gui.components.debug.DebugScreenEntryStatus.ALWAYS_ON : net.minecraft.client.gui.components.debug.DebugScreenEntryStatus.NEVER);
            System.out.println("rustdiag HITBOXES " + on);
            return true;
        }
        if (s.startsWith("attack ")) {
            boolean on = s.endsWith("on");
            attacking = on;
            attackTicks = 0;
            if (!on && mc.gameMode != null) {
                mc.gameMode.stopDestroyBlock();
            }
            if (on && mc.player != null && mc.gameMode != null) {
                net.minecraft.world.phys.HitResult hit = mc.hitResult;
                if (hit instanceof net.minecraft.world.phys.BlockHitResult b && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) {
                    mc.gameMode.startDestroyBlock(b.getBlockPos(), b.getDirection());
                } else if (hit instanceof net.minecraft.world.phys.EntityHitResult e) {
                    mc.gameMode.attack(mc.player, e.getEntity());
                }
                mc.player.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
            }
            System.out.println("rustdiag ATTACK " + on);
            return true;
        }
        if (s.equals("use")) {
            if (mc.gameMode != null && mc.player != null && mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult bh && bh.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) {
                mc.gameMode.useItemOn(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND, bh);
                mc.player.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
                System.out.println("rustdiag USE block " + bh.getBlockPos().toShortString());
            } else if (mc.gameMode != null && mc.player != null && mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult eh) {
                mc.gameMode.interact(mc.player, eh.getEntity(), eh, net.minecraft.world.InteractionHand.MAIN_HAND);
                mc.player.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
                System.out.println("rustdiag USE entity " + eh.getEntity().getId());
            } else if (mc.gameMode != null && mc.player != null) {
                mc.gameMode.useItem(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND);
                System.out.println("rustdiag USE air");
            } else {
                System.out.println("rustdiag USE rien");
            }
            return true;
        }
        if (s.startsWith("camera ")) {
            String m = s.substring(7).trim();
            mc.options.setCameraType(m.equals("back") ? net.minecraft.client.CameraType.THIRD_PERSON_BACK : m.equals("front") ? net.minecraft.client.CameraType.THIRD_PERSON_FRONT : net.minecraft.client.CameraType.FIRST_PERSON);
            System.out.println("rustdiag CAMERA " + mc.options.getCameraType());
            return true;
        }
        if (s.startsWith("fov ")) {
            mc.options.fov().set(Integer.parseInt(s.substring(4).trim()));
            System.out.println("rustdiag FOV " + mc.options.fov().get());
            return true;
        }
        if (s.startsWith("shot ")) {
            String name = s.substring(5).trim().replaceAll("[^a-zA-Z0-9_-]", "_") + ".png";
            net.minecraft.client.Screenshot.grab(mc.gameDirectory, name, mc.gameRenderer.mainRenderTarget(), 1, msg -> System.out.println("rustdiag SHOT " + name + " " + msg.getString()));
            return true;
        }
        if (s.equals("dump")) {
            last = "";
            settle = 1;
            return true;
        }
        return false;
    }

    public static void tick(Minecraft mc) {
        if (attacking && mc.player != null && mc.gameMode != null && mc.gui.screen() == null) {
            net.minecraft.world.phys.HitResult hit = mc.hitResult;
            if (hit instanceof net.minecraft.world.phys.BlockHitResult b && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) {
                mc.gameMode.continueDestroyBlock(b.getBlockPos(), b.getDirection());
                mc.player.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
            } else {
                mc.gameMode.stopDestroyBlock();
            }
            attackTicks++;
        }
        Screen screen = mc.gui.screen();
        if (!(screen instanceof AbstractContainerScreen<?> cs)) {
            if (!last.isEmpty()) {
                last = "";
                System.out.println("rustdiag SCREEN fermé");
            }
            return;
        }
        String text = describe(cs);
        if (text.equals(last)) {
            settle = 0;
            return;
        }
        if (++settle < 3) {
            return;
        }
        settle = 0;
        last = text;
        System.out.println(text);
    }

    private static String describe(AbstractContainerScreen<?> cs) {
        AbstractContainerMenu menu = cs.getMenu();
        StringBuilder b = new StringBuilder("rustdiag SCREEN \"").append(cs.getTitle().getString()).append("\" slots=").append(menu.slots.size());
        int top = menu.slots.size() - 36;
        for (int i = 0; i < Math.max(top, 0); i++) {
            Slot slot = menu.slots.get(i);
            ItemStack it = slot.getItem();
            if (it.isEmpty()) {
                continue;
            }
            b.append("\n  [").append(i).append("] ").append(it.getHoverName().getString());
            ItemLore lore = it.get(DataComponents.LORE);
            if (lore != null) {
                List<Component> lines = lore.lines();
                for (int k = 0; k < Math.min(lines.size(), 3); k++) {
                    b.append(" | ").append(lines.get(k).getString());
                }
            }
        }
        return b.toString();
    }
}
