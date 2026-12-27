package io.github.mindbound.createaerospace.compat;

import com.rieno.gadgetsandgizmos.lib.script.ScriptMethods;
import dan200.computercraft.api.lua.IArguments;
import dan200.computercraft.api.lua.ILuaContext;
import dan200.computercraft.api.lua.LuaException;
import dan200.computercraft.api.lua.MethodResult;
import dan200.computercraft.api.peripheral.IComputerAccess;
import dan200.computercraft.api.peripheral.IDynamicPeripheral;
import dan200.computercraft.api.peripheral.IPeripheral;
import dan200.computercraft.api.peripheral.PeripheralCapability;
import dev.mccastle91.createcontrolling.api.ConsoleApi;
import io.github.mindbound.createaerospace.AerospaceRegistry;
import io.github.mindbound.createaerospace.cockpit.PlateBlockEntity;
import io.github.mindbound.createaerospace.wire.FittingsBlockEntity;
import io.github.mindbound.createaerospace.wire.FittingsBlockEntity.Device;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.List;

/**
 * The {@link ComputerPorts} of a block for scripts on CC: Tweaked's computers. With that mod installed Gadgets & Gizmos' Lua nodes run on those too, and see no block without one of
 * these. Names and types are those a script finds without that mod. Loaded only with both.
 */
public final class ComputerPeripheral implements IDynamicPeripheral {

    private final BlockEntity block;
    private final List<String> names; // as they were when it was asked for: a part put on since makes another one

    private ComputerPeripheral(BlockEntity block) {
        this.block = block;
        names = methods().names().stream().sorted().toList();
    }

    public static void register(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(PeripheralCapability.get(), AerospaceRegistry.FITTINGS_ENTITY.get(), (b, side) -> of(b));
        event.registerBlockEntity(PeripheralCapability.get(), AerospaceRegistry.COCKPIT_PLATE_ENTITY.get(), (b, side) -> of(b));
        ConsoleApi.addLayoutListener(console -> {
            if (console instanceof PlateBlockEntity && console.getLevel() instanceof ServerLevel level) {
                level.invalidateCapabilities(console.getBlockPos()); // a computer beside it asks again only then
            }
        });
    }

    // asked within the server's tick, where an exception would stop it; it goes through all their adapters
    private static @Nullable ComputerPeripheral of(BlockEntity block) {
        return block instanceof FittingsBlockEntity f && Arrays.stream(Device.values()).noneMatch(f::has) ? null : ComputerPorts.safely(() -> new ComputerPeripheral(block), null);
    }

    private ScriptMethods methods() {
        return new ScriptMethods().data(block);
    }

    @Override
    public String getType() {
        return BuiltInRegistries.BLOCK.getKey(block.getBlockState().getBlock()).toString();
    }

    @Override
    public String[] getMethodNames() {
        return names.toArray(String[]::new);
    }

    @Override
    public MethodResult callMethod(IComputerAccess computer, ILuaContext context, int method, IArguments arguments) throws LuaException {
        List<Object> given = Arrays.asList(arguments.getAll()); // here: they are gone once this returns
        return context.executeMainThreadTask(() -> {
            if (block.isRemoved()) {
                throw new LuaException("The block is gone");
            }
            if (given.contains(null)) { // a reading that isn't there, handed on
                throw new LuaException("Expected a value, got nil");
            }
            try {
                return methods().call(names.get(method), given);
            } catch (LuaException e) {
                throw e;
            } catch (Exception e) {
                throw new LuaException(String.valueOf(e.getMessage()));
            }
        });
    }

    @Override
    public Object getTarget() {
        return block;
    }

    @Override
    public boolean equals(@Nullable IPeripheral other) {
        return other instanceof ComputerPeripheral p && p.block == block && p.names.equals(names);
    }
}
