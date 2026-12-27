package com.radiotowers.client;

import com.radiotowers.RadioTowersMod;
import com.radiotowers.registry.ModItems;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.neoforged.fml.ModList;

import java.lang.reflect.Method;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

public final class CuriosCompat {
    private static final AtomicBoolean WARNED = new AtomicBoolean();

    private CuriosCompat() {}

    public static boolean hasPortableRadio(Player player) {
        return hasCurio(player, ModItems.PORTABLE_RADIO.get());
    }

    public static boolean hasSynthesizer(Player player) {
        return hasCurio(player, ModItems.DIMENSIONAL_SYNTHESIZER.get());
    }

    public static boolean hasRemoteControl(Player player) {
        return hasCurio(player, ModItems.REMOTE_CONTROL.get());
    }

    public static boolean hasCurio(Player player, Item item) {
        return findCurioStack(player, item).isPresent();
    }

    public static Optional<net.minecraft.world.item.ItemStack> findCurioStack(Player player, Item item) {
        if (!ModList.get().isLoaded("curios")) return Optional.empty();
        try {
            Class<?> curiosApi = Class.forName("top.theillusivec4.curios.api.CuriosApi");
            Method inventoryMethod = curiosApi.getMethod("getCuriosInventory", LivingEntity.class);
            Object result = inventoryMethod.invoke(null, player);
            if (!(result instanceof Optional<?> optional) || optional.isEmpty()) return Optional.empty();
            Class<?> handlerType = Class.forName("top.theillusivec4.curios.api.type.inventory.ICuriosItemHandler");
            Method findMethod = handlerType.getMethod("findFirstCurio", Item.class);
            Object found = findMethod.invoke(optional.get(), item);
            if (!(found instanceof Optional<?> foundOptional) || foundOptional.isEmpty()) return Optional.empty();
            Object slotResult = foundOptional.get();
            Method stackMethod = slotResult.getClass().getMethod("stack");
            if (stackMethod.invoke(slotResult) instanceof net.minecraft.world.item.ItemStack stack && !stack.isEmpty()) {
                return Optional.of(stack);
            }
            return Optional.empty();
        } catch (ReflectiveOperationException | LinkageError e) {
            if (WARNED.compareAndSet(false, true)) {
                RadioTowersMod.LOGGER.warn("No se pudo consultar la ranura Curios; se omitirá la detección.", e);
            }
            return Optional.empty();
        }
    }
}
