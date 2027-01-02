package io.github.mindbound.createaerospace.rigging.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.simibubi.create.content.kinetics.deployer.DeployerBlock;
import com.simibubi.create.content.redstone.link.LinkBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.filtering.FilteringBehaviour;
import com.simibubi.create.foundation.item.render.SimpleCustomRenderer;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelNetwork;
import io.github.mindbound.createaerospace.aeropanel.client.AeroPanelKeys;
import io.github.mindbound.createaerospace.aeropanel.client.AeroPanelShapingMode;
import io.github.mindbound.createaerospace.airframe.client.AirframePainting;
import io.github.mindbound.createaerospace.airframe.client.AirframePulling;
import io.github.mindbound.createaerospace.rigging.RiggingTool;
import io.github.mindbound.createaerospace.wire.client.PilotSeat;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.client.settings.IKeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyModifier;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * The Rigging Tool on the client: what is on its wheel, and what is chosen there. Neither is saved or told to the server, which only hears what a click is to do. What the clicks do
 * is with the things they are for: {@link AeroPanelShapingMode}, {@link AirframePulling}, {@link AirframePainting} and the wires' own.
 */
public final class Rigging {

    private Rigging() {}

    static final String KEY = "create_aerospace.rigging.";

    /** Anything on the wheel: its name, what it does in a line, and its icon go by its own name. */
    public interface Entry {
        String name();

        /** The color of its group. */
        int color();

        default String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        default Component label() {
            return Component.translatable(KEY + id());
        }

        default Component tip() {
            return Component.translatable(KEY + id() + ".tip");
        }

        default void icon(GuiGraphics g, int x, int y, int size) {
            g.blitSprite(ResourceLocation.fromNamespaceAndPath(CreateAerospace.MOD_ID, "rigging/" + id()), x, y, size, size);
        }
    }

    public enum Group {
        SHAPE(0xFF56A3FF), SKIN(0xFF6ECD6E), WIRES(0xFFF2A63E);

        final int color;

        Group(int color) {
            this.color = color;
        }

        Component label() {
            return Component.translatable(KEY + "group." + name().toLowerCase(Locale.ROOT));
        }
    }

    /** What a click with the tool does: one of these at a time, in the order they lie on the wheel, clockwise from the top. */
    public enum Function implements Entry {
        PULL_POINTS(Group.SHAPE), ROUND_HOOP(Group.SHAPE),
        OPEN_CLOSE(Group.SKIN), EVERY_BAY(Group.SKIN), PAINT(Group.SKIN), SOLID_LIGHT(Group.SKIN),
        ONE_WIRE(Group.WIRES), NETWORK(Group.WIRES), ONE_PART(Group.WIRES), TAKE_OFF(Group.WIRES);

        public final Group group;

        Function(Group group) {
            this.group = group;
        }

        /** Its name where there is little room. */
        Component brief() {
            return I18n.exists(KEY + id() + ".brief") ? Component.translatable(KEY + id() + ".brief") : label();
        }

        @Override
        public int color() {
            return group.color;
        }
    }

    /** What stays on beside the function until it is turned off. */
    public enum Switch implements Entry {
        ONE_SURFACE(Group.SHAPE), IN_PLANE(Group.SHAPE), WHOLE_PIXELS(Group.SHAPE), ALL_HOOPS(Group.SHAPE), 
        /** No switch of the tool's: how the body is drawn that it was aimed at when the wheel opened. */
        THICK(Group.SKIN),
        SHOW_ALL(Group.WIRES);

        private final Group group;

        Switch(Group group) {
            this.group = group;
        }

        @Override
        public int color() {
            return group.color;
        }
    }

    enum Button implements Entry {
        UNDO, REDO, VALUES;

        @Override
        public int color() {
            return 0xFFFFFFFF;
        }
    }

    static Function chosen = Function.PULL_POINTS;
    static final Set<Switch> ON = EnumSet.noneOf(Switch.class);
    private static int ticks, quietUntil;

    /** What a click with the tool does now; null: it isn't in the main hand of somebody who may build, or that one flies, or a screen is open, but for its own wheel. */
    public static @Nullable Function now() {
        Minecraft mc = Minecraft.getInstance();
        return isReady() && (mc.screen == null || mc.screen instanceof RiggingWheel || mc.screen instanceof RiggingValues && chosen == Function.PULL_POINTS) ? chosen : null; // the points stay beside the numbers
    }

    static boolean isReady() {
        LocalPlayer player = Minecraft.getInstance().player;
        return player != null && RiggingTool.isTool(player.getMainHandItem()) && player.mayBuild() && !PilotSeat.isFlying();
    }

    /** Whether it is for wires, also while a screen is open: they are to look the same behind it. */
    public static boolean isForWires() {
        return isReady() && chosen.group == Group.WIRES;
    }

    /** Whether the boxes round hidden parts of other mods show: where a click would bring one back, or as {@link Switch#SHOW_ALL} says. */
    public static boolean showsHiddenParts() {
        return isReady() && chosen == Function.ONE_PART || isOn(Switch.SHOW_ALL);
    }

    public static boolean isOn(Switch s) {
        return ON.contains(s);
    }

    /** Whether a switch is on, or its key held, which does the same for as long. */
    public static boolean isOn(Switch s, KeyMapping key) {
        return ON.contains(s) || key.isDown() || AeroPanelKeys.held(key);
    }

    /** Whether the action bar is to be left alone: the server's answer stands there, or the wheel lies over it. */
    public static boolean isQuiet() {
        return ticks < quietUntil || Minecraft.getInstance().screen != null;
    }

    public static void quiet() {
        quietUntil = ticks + 40;
    }

    static void undo(boolean redo) {
        PacketDistributor.sendToServer(new AeroPanelNetwork.History(redo));
        AirframePulling.undone();
        AeroPanelShapingMode.undone();
        quiet();
    }

    private static final IKeyConflictContext IN_HAND = new IKeyConflictContext() {
        @Override
        public boolean isActive() {
            return isInHand() && Minecraft.getInstance().screen == null;
        }

        @Override
        public boolean conflicts(IKeyConflictContext other) {
            return other == this;
        }
    };
    public static final KeyMapping WHEEL = new KeyMapping("key.create_aerospace.rigging_wheel", IN_HAND, KeyModifier.NONE, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_TAB, AeroPanelKeys.CATEGORY);
    private static boolean wasDown, wasOpened;

    private static boolean isInHand() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.isSpectator() || PilotSeat.isFlying()) { // an open screen lets go of stick and pedals
            return false;
        }
        // in the off hand it paints with a block; a tool beside it may have a menu of its own on the same key
        ItemStack main = mc.player.getMainHandItem();
        return RiggingTool.isTool(main) || RiggingTool.isTool(mc.player.getOffhandItem()) && (main.isEmpty() || main.getItem() instanceof BlockItem || main.is(AerospaceRegistry.AIRFRAME_COVER));
    }

    /** Whether the wheel's key is held, asked of the keyboard itself: a mapping misses its key coming up while its context is off, and isn't down while one sneaks. */
    private static boolean isHeld() {
        InputConstants.Key key = WHEEL.getKey();
        return WHEEL.getKeyModifier().isActive(null) && switch (key.getType()) {
            case KEYSYM -> AeroPanelKeys.held(WHEEL);
            case MOUSE -> GLFW.glfwGetMouseButton(Minecraft.getInstance().getWindow().getWindow(), key.getValue()) == GLFW.GLFW_PRESS;
            case SCANCODE -> WHEEL.isDown(); // GLFW can't be asked for it
        };
    }

    public static void init(IEventBus modBus) {
        modBus.addListener((RegisterKeyMappingsEvent event) -> event.register(WHEEL));
        modBus.addListener((RegisterClientExtensionsEvent event) -> event.registerItem(SimpleCustomRenderer.create(AerospaceRegistry.RIGGING_TOOL.get(), new RiggingToolRenderer()), AerospaceRegistry.RIGGING_TOOL));
        modBus.addListener((RegisterGuiLayersEvent event) -> event.registerAbove(VanillaGuiLayers.HOTBAR, CreateAerospace.id("rigging"), Rigging::draw));
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> {
            Minecraft mc = Minecraft.getInstance();
            ticks++;
            for (boolean redo : AeroPanelShapingMode.isDragging() || AirframePulling.isDragging() ? new boolean[0] : new boolean[] {false, true}) { // pressed in the middle of a drag it waits for its end
                while ((redo ? AeroPanelKeys.REDO : AeroPanelKeys.UNDO).consumeClick()) {
                    undo(redo);
                }
            }
            boolean down = isHeld();
            if (down && !wasDown && IN_HAND.isActive()) {
                mc.setScreen(new RiggingWheel());
                mc.gui.setOverlayMessage(Component.empty(), false);
                wasOpened = true;
            }
            wasDown = down;
        });
        NeoForge.EVENT_BUS.addListener(EventPriority.LOW, Rigging::onInteraction);
        NeoForge.EVENT_BUS.addListener((RenderLevelStageEvent event) -> {
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES && Minecraft.getInstance().screen instanceof RiggingValues panel) {
                panel.mark(event);
            }
        });
    }

    /** A click with the tool that nothing took goes on to the block there, a chest or a door. Not where the tool itself would go in, nor what is in the other hand to paint a skin with. */
    private static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.isCanceled() || event.isPickBlock() || mc.player == null || mc.level == null || !RiggingTool.isTool(mc.player.getMainHandItem())) {
            return;
        }
        BlockPos hit = mc.hitResult instanceof BlockHitResult h && h.getType() == HitResult.Type.BLOCK ? h.getBlockPos() : null;
        ItemStack other = mc.player.getOffhandItem();
        if (event.isAttack() ? hit != null // it breaks no block: no cracks either
                : event.getHand() == InteractionHand.OFF_HAND ? other.getItem() instanceof BlockItem && !other.has(DataComponents.FOOD) || other.is(AerospaceRegistry.AIRFRAME_COVER)
                // a link's frequency, a funnel's filter and a deployer's hand take what one holds
                : hit != null && !mc.player.isShiftKeyDown() && (BlockEntityBehaviour.get(mc.level, hit, LinkBehaviour.TYPE) != null || BlockEntityBehaviour.get(mc.level, hit, FilteringBehaviour.TYPE) != null
                || mc.level.getBlockState(hit).getBlock() instanceof DeployerBlock)) {
            event.setCanceled(true);
            event.setSwingHand(false);
        }
    }

    /** What to show as the tool's function: in the off hand it goes by what the main hand holds. */
    static Function shown() {
        ItemStack main = Objects.requireNonNull(Minecraft.getInstance().player).getMainHandItem();
        return RiggingTool.isTool(main) ? chosen : main.isEmpty() ? Function.OPEN_CLOSE : Function.PAINT;
    }

    /** What the tool does, and the switches that are on for it, to the left of the hearts: over the off hand's slot and what Quark draws beside it, under the chat. */
    private static void draw(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || !isInHand() || mc.screen instanceof RiggingWheel) {
            return;
        }
        Font font = mc.font;
        Function does = shown();
        List<Switch> on = ON.stream().filter(s -> s == Switch.SHOW_ALL || s.group == does.group).toList();
        Component text = wasOpened ? does.label() : Component.translatable(KEY + "first", WHEEL.getTranslatedKeyMessage(), does.label()); // nothing else on the screen tells of the wheel
        int right = g.guiWidth() / 2 - 95, name = font.width(text) + 8, wide = 20 + 18 * on.size() + name;
        boolean named = right - wide >= 2; // or there is no room for the name
        if (!named) {
            wide -= name;
        }
        int x = right - wide, y = g.guiHeight() - 40;
        box(g, x, y, wide, 20, 0xA0161C26);
        g.fill(x + 1, y + 19, right - 1, y + 20, does.color());
        for (Switch s : on) {
            s.icon(g, x + 2, y + 1, 16);
            x += 18;
        }
        does.icon(g, x + 2, y + 1, 16);
        if (named) {
            g.drawString(font, text, x + 22, y + 6, 0xFFDEE2E8);
        }
    }

    /** A rectangle without its four corner pixels. */
    static void box(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x + 1, y, x + w - 1, y + h, color);
        g.fill(x, y + 1, x + 1, y + h - 1, color);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
    }
}
