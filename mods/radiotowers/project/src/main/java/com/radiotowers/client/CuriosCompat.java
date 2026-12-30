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
            // Sin depender del paquete de ICuriosItemHandler (movido en Curios 9.5):
            // se busca findFirstCurio sobre la clase real del handler devuelto.
            Object handler = optional.get();
            Method findMethod = findMethod(handler.getClass(), "findFirstCurio", Item.class);
            if (findMethod == null) return Optional.empty();
            Object found = findMethod.invoke(handler, item);
            if (!(found instanceof Optional<?> foundOptional) || foundOptional.isEmpty()) return Optional.empty();
            Object slotResult = foundOptional.get();
            Method stackMethod = slotResult.getClass().getMethod("stack");
            if (stackMethod.invoke(slotResult) instanceof net.minecraft.world.item.ItemStack stack && !stack.isEmpty()) {
                return Optional.of(stack);
            }
            return Optional.empty();
        } catch (ReflectiveOperationException | LinkageError e) {
            if (WARNED.compareAndSet(false, true)) {
                if (e instanceof ClassNotFoundException) {
                    // Curios no esta en el pack (o su API cambio de sitio): ausencia
                    // esperada, un aviso de una linea sin stacktrace en el log.
                    RadioTowersMod.LOGGER.warn("Curios no disponible en este pack ({}); detección por ranuras omitida.", e.getMessage());
                } else {
                    RadioTowersMod.LOGGER.warn("No se pudo consultar la ranura Curios; se omitirá la detección.", e);
                }
            }
            return Optional.empty();
        }
    }

    /** Metodo publico por nombre en la clase, sus interfaces o su superclase; null si no esta. */
    private static Method findMethod(Class<?> type, String name, Class<?>... params) {
        try {
            Method m = type.getMethod(name, params);
            m.setAccessible(true);
            return m;
        } catch (NoSuchMethodException ignored) {
        }
        for (Class<?> iface : type.getInterfaces()) {
            Method m = findMethod(iface, name, params);
            if (m != null) return m;
        }
        Class<?> parent = type.getSuperclass();
        return parent == null ? null : findMethod(parent, name, params);
    }
}
