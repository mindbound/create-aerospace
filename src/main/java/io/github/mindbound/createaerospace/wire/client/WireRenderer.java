package io.github.mindbound.createaerospace.wire.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.CreateAerospace;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelBlockEntity;
import io.github.mindbound.createaerospace.aeropanel.AeroPanelHingeBar;
import io.github.mindbound.createaerospace.airframe.client.HiddenPartsClient;
import io.github.mindbound.createaerospace.rigging.client.Rigging;
import io.github.mindbound.createaerospace.wing.WingHinges;
import io.github.mindbound.createaerospace.wire.SpoolBlockEntity;
import io.github.mindbound.createaerospace.wire.WireKeeper;
import io.github.mindbound.createaerospace.wire.WirePath;
import io.github.mindbound.createaerospace.wire.Wires;
import net.createmod.catnip.animation.AnimationTickHolder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Draws the wires and the collars of their bearings, from a list of its own: a wire is far longer than the block that keeps it, and a wing's own
 * mesh knows nothing of them. With the Rigging Tool for wires or a part of a wire drive in hand all of them show, hidden ones too, dashed, and also through what is in front of
 * them: with the tool each network in a color of its own; with a part one from a servo with its pulled strand red and the other blue, one between two flaps or two spools in light steel, as
 * either may be the one that pulls. So do the outlines of other mods' parts that are hidden. The strands between spools run with them, but not in a network's color: light and dark by turns would look dashed.
 */
public final class WireRenderer {

    /** For what is behind something: position and color only, the depth left alone. */
    public static final RenderType BEHIND = Types.BEHIND;

    private WireRenderer() {}

    private static final double FAR = 128, PIECE = 2, DASH = 0.25, HALF = 1 / 64.0;
    /** The same for a wire between spools; how long a light and a dark stretch of it are together, half of what a drum winds on in a turn; and how near they are drawn. */
    private static final double HALF_BELT = 1 / 40.0, STRETCH = Math.PI * WirePath.DRUM, STRETCHES = 32;
    private static final int STEEL = 0xFF797E7B, STEEL_DARK = 0xFF626662, STEEL_LIGHT = 0xFFB4C1B8, RED = 0xFFD0483C, BLUE = 0xFF4C7CD0, CUT = 0xFFF09020, LIT = 0xFFFFE860, FAINT = 0x80FFFFFF;

    private abstract static class Types extends RenderStateShard {
        private Types() {
            super("", () -> {}, () -> {});
        }

        static final RenderType WIRE = RenderType.create("create_aerospace_wire", DefaultVertexFormat.POSITION_COLOR_LIGHTMAP, VertexFormat.Mode.QUADS, 1 << 14, false, false,
                RenderType.CompositeState.builder().setShaderState(RENDERTYPE_LEASH_SHADER).setTextureState(NO_TEXTURE).setCullState(NO_CULL).setLightmapState(LIGHTMAP).createCompositeState(false));
        /** Only where it is behind something: "no depth test" sets nothing and goes by who drew before. */
        static final RenderType BEHIND = RenderType.create("create_aerospace_wire_behind", DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS, 1 << 14, false, true,
                RenderType.CompositeState.builder().setShaderState(POSITION_COLOR_SHADER).setTransparencyState(TRANSLUCENT_TRANSPARENCY).setCullState(NO_CULL)
                        .setDepthTestState(GREATER_DEPTH_TEST).setWriteMaskState(COLOR_WRITE).createCompositeState(false));
    }

    /** What a drawing goes by: a craft's pose (null: the ground), the camera, and how large a pixel is a block away. */
    private record View(ClientLevel level, @Nullable ClientSubLevel craft, Vec3 camera, double pixel, boolean behind, VertexConsumer to) {
        Vec3 seen(Vec3 at) {
            return (craft == null ? at : craft.renderPose().transformPosition(at)).subtract(camera);
        }

        int light(Vec3 at) {
            int light = LevelRenderer.getLightColor(level, BlockPos.containing(at));
            return craft == null ? light : craft.scaleLightColor(light);
        }
    }

    static void onRenderLevel(RenderLevelStageEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (level == null || event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
            return;
        }
        WirePicking.update(level, event.getPartialTick().getGameTimeDeltaPartialTick(false));
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        Vec3 camera = event.getCamera().getPosition();
        double pixel = 2 / (event.getProjectionMatrix().m11() * minecraft.getWindow().getHeight());
        List<WireKeeper> keepers = Wires.shown(level);
        boolean all = WirePicking.looks(minecraft.player);
        if (all) { // what is behind something first, or a strand behind another one would show through that
            wires(minecraft, level, keepers, camera, pixel, true, true, buffers.getBuffer(Types.BEHIND));
            buffers.endBatch(Types.BEHIND);
        }
        VertexConsumer solid = buffers.getBuffer(Sheets.solidBlockSheet());
        TextureAtlasSprite sprite = minecraft.getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(CreateAerospace.id("block/wire_bearing"));
        for (WireKeeper keeper : keepers) {
            View view = view(level, keeper.getBlockPos(), camera, pixel, false, solid);
            if (keeper instanceof AeroPanelBlockEntity panel && WirePicking.isDrawn(panel.getBlockPos(), Wires.BEARING, false) && view.seen(panel.collar().at()).length() < FAR) {
                collar(view, panel, sprite, isLit(panel));
            }
        }
        buffers.endBatch(Sheets.solidBlockSheet());
        wires(minecraft, level, keepers, camera, pixel, false, all, buffers.getBuffer(Types.WIRE));
        buffers.endBatch(Types.WIRE);
    }

    private static void wires(Minecraft minecraft, ClientLevel level, List<WireKeeper> keepers, Vec3 camera, double pixel, boolean behind, boolean all, VertexConsumer to) {
        for (WireKeeper keeper : keepers) {
            View view = view(level, keeper.getBlockPos(), camera, pixel, behind, to);
            if (behind) {
                node(view, Wires.placeOrCell(level, keeper.spot()), 0.07, isLit(keeper) ? LIT : keeper instanceof AeroPanelBlockEntity panel && panel.collar().loose() ? CUT : STEEL);
            }
            for (Wires.Wire wire : keeper.wires()) {
                if ((all || wire.isShown()) && !WirePicking.isLit(keeper, wire)) {
                    int color = Wires.isCut(level, keeper, wire) || WirePicking.isLoose(level, keeper, wire) ? CUT : WirePicking.color(keeper, wire);
                    wire(view, WirePath.of(level, keeper, wire), all, color == 0 && !wire.end().isSource() ? STEEL_LIGHT : color, run(keeper), !wire.isShown());
                }
            }
        }
        for (WireKeeper keeper : WirePicking.lit() == null ? List.<WireKeeper>of() : keepers) { // last, or another wire over the same hooks would cover it
            for (Wires.Wire wire : keeper.wires()) {
                if (WirePicking.isLit(keeper, wire)) {
                    wire(view(level, keeper.getBlockPos(), camera, pixel, behind, to), WirePath.of(level, keeper, wire), all, LIT, run(keeper), !wire.isShown());
                }
            }
        }
        WirePicking.Lit lit = WirePicking.lit();
        BlockPos part = lit != null && lit.at() == null ? lit.pos() : null; // another mod's
        if (Rigging.showsHiddenParts()) {
            HiddenPartsClient.places().stream().filter(pos -> !pos.equals(part)).forEach(pos -> outline(view(level, pos, camera, pixel, behind, to), pos, 0xFFFFFFFF, true));
        }
        if (part != null) {
            outline(view(level, part, camera, pixel, behind, to), part, LIT, lit.hidden());
        }
        laying(minecraft, new View(level, null, camera, pixel, behind, to));
    }

    private static void outline(View view, BlockPos pos, int color, boolean dashed) {
        if (view.seen(pos.getCenter()).length() > FAR) {
            return;
        }
        Shapes.create(WirePicking.box(view.level, pos, Minecraft.getInstance().player)).forAllEdges((x, y, z, u, v, w) -> {
            Vec3 a = view.seen(new Vec3(x, y, z)), b = view.seen(new Vec3(u, v, w)); // only its ends: a whole tank may be hidden
            int pieces = dashed ? dashes(a.distanceTo(b)) : 1;
            for (int n = 0; n < pieces; n += 2) {
                ribbon(view, a.lerp(b, n / (double) pieces), a.lerp(b, (n + 1) / (double) pieces), HALF / 2, color, LightTexture.FULL_BRIGHT);
            }
        });
    }

    // How many pieces a line has of which every other one shows, so that there is a dash at either end.
    private static int dashes(double length) {
        return 2 * (int) Math.ceil(length / DASH / 2) + 1;
    }

    private static View view(ClientLevel level, BlockPos pos, Vec3 camera, double pixel, boolean behind, VertexConsumer to) {
        return new View(level, Sable.HELPER.getContainingClient(pos), camera, pixel, behind, to);
    }

    private static boolean isLit(WireKeeper bearing) {
        WirePicking.Lit lit = WirePicking.lit();
        return lit != null && lit.at() == bearing && lit.wire() == null;
    }

    /** How far a spool's red strands have run, of a light and a dark stretch; null: not a spool. By Create's clock, 0.3 degrees a tick for each turn a minute, as the drum. */
    private static @Nullable Double run(WireKeeper keeper) {
        if (!(keeper instanceof SpoolBlockEntity spool)) {
            return null;
        }
        double turned = (AnimationTickHolder.getTicks(spool.getLevel()) + (double) AnimationTickHolder.getPartialTicks(spool.getLevel())) * spool.getSpeed() * 0.3 / 180;
        return turned % 1 * spool.axes().facing().getAxisDirection().getStep();
    }

    /**
     * @param both   the color of both strands where they show; 0: red and blue
     * @param run    between spools {@link #run}, else null
     * @param dashed it is hidden
     */
    private static void wire(View view, WirePath path, boolean shows, int both, @Nullable Double run, boolean dashed) {
        double before = 0; // the length of the legs before this one
        double half = run == null ? HALF : HALF_BELT;
        for (int k = 0; k + 1 < path.places().size(); before += path.places().get(k).distanceTo(path.places().get(++k))) {
            Vec3 a = path.places().get(k), b = path.places().get(k + 1), ra = path.red().get(k), rb = path.red().get(k + 1);
            double length = a.distanceTo(b);
            int pieces = dashed ? dashes(length) : Math.max(1, (int) Math.ceil(length / PIECE));
            for (int n = 0; n < pieces; n += dashed ? 2 : 1) {
                double s = n / (double) pieces, t = (n + 1) / (double) pieces;
                Vec3 p = a.lerp(b, s), q = a.lerp(b, t), rp = ra.lerp(rb, s), rq = ra.lerp(rb, t);
                double far = view.seen(p.lerp(q, 0.5)).length();
                if (far > FAR) {
                    continue;
                }
                int light = view.behind ? 0 : brighter(view.light(p), view.light(q)); // or it comes out of a hull dark
                int plain = run == null && n % 2 != 0 ? STEEL_DARK : STEEL;
                if (run != null && !path.isCut() && !dashed && far < STRETCHES && (!shows || both == STEEL_LIGHT)) {
                    int color = shows ? both : plain;
                    stretches(view, p.add(rp), q.add(rq), before + s * length, before + t * length, run, color, light);
                    stretches(view, p.subtract(rp), q.subtract(rq), before + s * length, before + t * length, -run, color, light);
                    continue;
                }
                if (2 * Math.max(rp.length(), rq.length()) < 2.5 * view.pixel * far) { // the two would run together
                    ribbon(view, view.seen(p), view.seen(q), half, !shows || both == 0 ? plain : both, light);
                    continue;
                }
                ribbon(view, view.seen(p.add(rp)), view.seen(q.add(rq)), half, !shows ? plain : both == 0 ? RED : both, light);
                ribbon(view, view.seen(p.subtract(rp)), view.seen(q.subtract(rq)), half, !shows ? plain : both == 0 ? BLUE : both, light);
            }
        }
        if (view.behind) {
            path.places().subList(1, path.places().size()).forEach(at -> node(view, at, 0.04, both == 0 ? STEEL : both));
        }
    }

    // A piece of a strand between two places along the wire, light and dark by turns.
    private static void stretches(View view, Vec3 p, Vec3 q, double from, double to, double run, int color, int light) {
        Vec3 a = view.seen(p), way = view.seen(q).subtract(a).scale(1 / (to - from));
        long k = (long) Math.floor((from / STRETCH - run) * 2);
        for (double at = from; at < to; k++) {
            double end = Math.min(to, ((k + 1) / 2.0 + run) * STRETCH);
            ribbon(view, a.add(way.scale(at - from)), a.add(way.scale(end - from)), HALF_BELT, k % 2 == 0 ? color : darker(color), light);
            at = end;
        }
    }

    private static int darker(int argb) {
        return argb & 0xFF000000 | (argb >> 1 & 0x7F7F7F) + (argb >> 3 & 0x1F1F1F);
    }

    // The way of the wire in hand so far, and on to where the player looks.
    private static void laying(Minecraft minecraft, View view) {
        Wires.Laying laying = minecraft.player == null ? null : WirePicking.wireInHand(minecraft.player).get(AerospaceRegistry.LAYING);
        if (laying == null || laying.spots().isEmpty() || laying.dimension() != view.level.dimension()) {
            return;
        }
        BlockHitResult hit = WirePicking.blockHit();
        Vec3 before = null;
        for (Wires.Spot spot : laying.spots()) {
            Vec3 at = Wires.place(view.level, spot);
            if (at == null) {
                return;
            }
            at = seen(view, spot.pos(), at);
            if (before != null) {
                ribbon(view, before, at, HALF, STEEL | 0xFFFFFF, LightTexture.FULL_BRIGHT);
            }
            before = at;
        }
        Vec3 to = hit == null ? minecraft.player.getLookAngle().scale(minecraft.player.blockInteractionRange()) : seen(view, hit.getBlockPos(), hit.getLocation());
        ribbon(view, before, to, HALF, !laying.isMark() && before.distanceTo(to) > Wires.LEG ? CUT : 0xFFFFFFFF, LightTexture.FULL_BRIGHT);
    }

    private static Vec3 seen(View view, BlockPos on, Vec3 at) {
        ClientSubLevel craft = Sable.HELPER.getContainingClient(on);
        Pose3dc pose = craft == null ? null : craft.renderPose();
        return (pose == null ? at : pose.transformPosition(at)).subtract(view.camera);
    }

    private static int brighter(int a, int b) {
        return Math.max(a & 0xFFFF, b & 0xFFFF) | Math.max(a >>> 16, b >>> 16) << 16;
    }

    // Turned to the camera, never thinner than a pixel.
    private static void ribbon(View view, Vec3 p, Vec3 q, double half, int color, int light) {
        Vec3 middle = p.lerp(q, 0.5), side = q.subtract(p).cross(middle).normalize().scale(Math.max(half, 0.6 * view.pixel * middle.length()));
        int argb = view.behind ? color & FAINT : color;
        vertex(view, p.add(side), argb, light);
        vertex(view, p.subtract(side), argb, light);
        vertex(view, q.subtract(side), argb, light);
        vertex(view, q.add(side), argb, light);
    }

    private static void node(View view, Vec3 at, double half, int color) {
        Vec3 p = view.seen(at);
        if (p.length() > FAR) {
            return;
        }
        Vec3 left = p.cross(new Vec3(0, 1, 0)).normalize().scale(half), up = left.cross(p).normalize().scale(half);
        for (Vec3 corner : List.of(p.add(left).add(up), p.subtract(left).add(up), p.subtract(left).subtract(up), p.add(left).subtract(up))) {
            vertex(view, corner, color & FAINT, 0);
        }
    }

    private static void vertex(View view, Vec3 p, int argb, int light) {
        VertexConsumer v = view.to.addVertex((float) p.x, (float) p.y, (float) p.z).setColor(argb);
        if (!view.behind) {
            v.setLight(light);
        }
    }

    // An eight-sided collar round the hinge's bar, clear of its corners.
    private static void collar(View view, AeroPanelBlockEntity panel, TextureAtlasSprite sprite, boolean lit) {
        WingHinges.Collar c = panel.collar();
        Vec3 up = Vec3.atLowerCornerOf(panel.axes().facing().getNormal()), along = c.axis(), across = along.cross(up).normalize(), over = across.cross(along);
        double r = Math.max(c.half() + AeroPanelHingeBar.PROUD, AeroPanelHingeBar.LEAST) / Math.cos(Math.PI / 8) / Math.cos(Math.PI / 8) + 1 / 64.0, half = 2 / 16.0;
        int color = lit ? LIT : 0xFFFFFFFF, light = lit ? LightTexture.FULL_BRIGHT : brighter(view.light(c.at().add(up.scale(0.55))), view.light(c.at().subtract(up.scale(0.55))));
        Vec3[] ring = new Vec3[8];
        for (int s = 0; s < 8; s++) {
            double angle = Math.PI / 4 * (s - 0.5);
            ring[s] = across.scale(r * Math.sin(angle)).add(over.scale(r * Math.cos(angle)));
        }
        Vec3 end = along.scale(half);
        for (int s = 0; s < 8; s++) {
            Vec3 a = ring[s], b = ring[(s + 1) % 8];
            face(view, c.at(), new Vec3[] {a.subtract(end), a.add(end), b.add(end), b.subtract(end)}, a.add(b), new double[] {0, s, 4, s, 4, s + 1, 0, s + 1}, sprite, color, light);
        }
        for (int sign = -1; sign <= 1; sign += 2) {
            for (int s = 0; s < 6; s += 2) {
                Vec3 e = end.scale(sign);
                face(view, c.at(), new Vec3[] {ring[0].add(e), ring[s + 1].add(e), ring[s + 2].add(e), ring[(s + 3) % 8].add(e)}, e, new double[] {0, 8, 4, 8, 4, 12, 0, 12}, sprite, color, light);
            }
        }
    }

    // Counterclockwise as seen from where its normal points.
    private static void face(View view, Vec3 at, Vec3[] corners, Vec3 out, double[] uv, TextureAtlasSprite sprite, int color, int light) {
        boolean turned = corners[1].subtract(corners[0]).cross(corners[2].subtract(corners[0])).dot(out) < 0;
        Vec3 n = view.craft == null ? out.normalize() : view.craft.renderPose().transformNormal(out).normalize();
        for (int i = 0; i < 4; i++) {
            int k = turned ? 3 - i : i;
            Vec3 p = view.seen(at.add(corners[k]));
            view.to.addVertex((float) p.x, (float) p.y, (float) p.z).setColor(color).setUv(sprite.getU((float) uv[2 * k] / 16), sprite.getV((float) uv[2 * k + 1] / 16))
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal((float) n.x, (float) n.y, (float) n.z);
        }
    }
}
