package io.github.mindbound.createaerospace.aeropanel.client;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.mindbound.createaerospace.airframe.client.AirframePainting;
import io.github.mindbound.createaerospace.airframe.client.AirframePulling;
import io.github.mindbound.createaerospace.rigging.client.Rigging;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.IKeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyModifier;
import org.lwjgl.glfw.GLFW;

/**
 * The shaping mode's keys, also for a body's hoops, rebindable under "Create: Aerospace". They act only while such a mode is on, undo and redo
 * with the tool in hand, so they share keys with other mods' bindings without conflicts. Shift is
 * left alone: sneaking changes the eye height in the middle of a drag.
 */
public final class AeroPanelKeys {

    private AeroPanelKeys() {}

    public static final String CATEGORY = "key.categories.create_aerospace";

    /** Active only in the shaping mode with no screen open. */
    public static final IKeyConflictContext SHAPING = new IKeyConflictContext() {
        @Override
        public boolean isActive() {
            return isShaping() && Minecraft.getInstance().screen == null;
        }

        @Override
        public boolean conflicts(IKeyConflictContext other) {
            return other == this;
        }
    };

    /** Active with the Rigging Tool in the main hand, but for the wires, which have no undo; in the off hand only at a skin: other mods undo by the same keys. */
    private static final IKeyConflictContext EDITING = new IKeyConflictContext() {
        @Override
        public boolean isActive() {
            return Minecraft.getInstance().screen == null && (Rigging.now() != null && !Rigging.isForWires() || AirframePainting.isAtPanel());
        }

        @Override
        public boolean conflicts(IKeyConflictContext other) {
            return other == this || other == SHAPING;
        }
    };

    /** Active only while a body's hoops are pulled: its key is another one while panels are shaped. */
    private static final IKeyConflictContext PULLING = new IKeyConflictContext() {
        @Override
        public boolean isActive() {
            return AirframePulling.isOn() && Minecraft.getInstance().screen == null;
        }

        @Override
        public boolean conflicts(IKeyConflictContext other) {
            return other == this;
        }
    };

    /** Held when a drag starts on an edge point: the point moves in the panel's plane, across its edge. */
    public static final KeyMapping IN_PLANE = key("in_plane", SHAPING, KeyModifier.NONE, GLFW.GLFW_KEY_X);
    /** Held while dragging: whole pixels (1/16 block) instead of 1/128. */
    public static final KeyMapping SNAP = key("snap", SHAPING, KeyModifier.NONE, GLFW.GLFW_KEY_C);
    /** Held when a pull starts: every hoop of the body with the same size there goes along. */
    public static final KeyMapping ALL_HOOPS = key("all_hoops", PULLING, KeyModifier.NONE, GLFW.GLFW_KEY_X);
    public static final KeyMapping UNDO = key("undo", EDITING, KeyModifier.CONTROL, GLFW.GLFW_KEY_Z);
    public static final KeyMapping REDO = key("redo", EDITING, KeyModifier.CONTROL, GLFW.GLFW_KEY_Y);

    /** Whether the Rigging Tool shapes something now: panels, or a body's hoops. */
    public static boolean isShaping() {
        return AeroPanelShapingMode.isOn() || AirframePulling.isOn();
    }

    private static KeyMapping key(String name, IKeyConflictContext when, KeyModifier modifier, int key) {
        return new KeyMapping("key.create_aerospace." + name, when, modifier, InputConstants.Type.KEYSYM, key, CATEGORY);
    }

    static void register(RegisterKeyMappingsEvent event) {
        event.register(IN_PLANE);
        event.register(SNAP);
        event.register(ALL_HOOPS);
        event.register(UNDO);
        event.register(REDO);
    }

    /** Whether a key is held now (works for modifier keys such as Left Alt, which never register a click). */
    public static boolean held(KeyMapping key) {
        InputConstants.Key bound = key.getKey();
        long window = Minecraft.getInstance().getWindow().getWindow();
        return bound.getType() == InputConstants.Type.KEYSYM && bound.getValue() != InputConstants.UNKNOWN.getValue()
                && InputConstants.isKeyDown(window, bound.getValue());
    }
}
