package io.github.mindbound.createaerospace.aeropanel.client;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.mindbound.createaerospace.airframe.client.AirframePainting;
import io.github.mindbound.createaerospace.airframe.client.AirframePulling;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.IKeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyModifier;
import org.lwjgl.glfw.GLFW;

/**
 * The shaping mode's keys, also for a body's hoops, rebindable under "Create: Aerospace". They act only while such a mode is on, so they share
 * keys with other mods' bindings without conflicts (Create's tool menu and toolbelt are on Left Alt too). Shift is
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

    /** Active also while a wrench in the off hand paints a body's skin. */
    private static final IKeyConflictContext EDITING = new IKeyConflictContext() {
        @Override
        public boolean isActive() {
            return SHAPING.isActive() || AirframePainting.isAtPanel();
        }

        @Override
        public boolean conflicts(IKeyConflictContext other) {
            return other == this || other == SHAPING;
        }
    };

    /** Active only while a wrench in the off hand paints a body's skin. */
    private static final IKeyConflictContext PAINTING = new IKeyConflictContext() {
        @Override
        public boolean isActive() {
            return AirframePainting.isAtPanel();
        }

        @Override
        public boolean conflicts(IKeyConflictContext other) {
            return other == this || other == EDITING;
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

    /** Held while dragging: only the surface you look at moves (the thickness lock off). */
    public static final KeyMapping ONE_SURFACE = key("one_surface", SHAPING, KeyModifier.NONE, GLFW.GLFW_KEY_LEFT_ALT);
    /** Held when a drag starts on an edge point: the point moves in the panel's plane, across its edge. */
    public static final KeyMapping IN_PLANE = key("in_plane", SHAPING, KeyModifier.NONE, GLFW.GLFW_KEY_X);
    /** Held while dragging: whole pixels (1/16 block) instead of 1/128. */
    public static final KeyMapping SNAP = key("snap", SHAPING, KeyModifier.NONE, GLFW.GLFW_KEY_C);
    /** Held when a pull starts: every hoop of the body with the same size there goes along. */
    public static final KeyMapping ALL_HOOPS = key("all_hoops", PULLING, KeyModifier.NONE, GLFW.GLFW_KEY_X);
    /** Whether a body's skin is solid. */
    public static final KeyMapping SOLID = key("solid", PAINTING, KeyModifier.NONE, GLFW.GLFW_KEY_X);
    /** How a solid skin is drawn. */
    public static final KeyMapping THICK = key("thick", PAINTING, KeyModifier.NONE, GLFW.GLFW_KEY_C);
    public static final KeyMapping UNDO = key("undo", EDITING, KeyModifier.CONTROL, GLFW.GLFW_KEY_Z);
    public static final KeyMapping REDO = key("redo", EDITING, KeyModifier.CONTROL, GLFW.GLFW_KEY_Y);

    /** Whether the wrench shapes something now: panels, or a body's hoops. */
    public static boolean isShaping() {
        return AeroPanelShapingMode.isOn() || AirframePulling.isOn();
    }

    private static KeyMapping key(String name, IKeyConflictContext when, KeyModifier modifier, int key) {
        return new KeyMapping("key.create_aerospace." + name, when, modifier, InputConstants.Type.KEYSYM, key, CATEGORY);
    }

    static void register(RegisterKeyMappingsEvent event) {
        event.register(ONE_SURFACE);
        event.register(IN_PLANE);
        event.register(SNAP);
        event.register(ALL_HOOPS);
        event.register(SOLID);
        event.register(THICK);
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
