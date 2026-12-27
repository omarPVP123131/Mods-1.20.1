package com.radiotowers.item;

import com.radiotowers.client.ClientScreenOpener;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModList;

import java.lang.reflect.Method;

/**
 * Libro guia interactivo in-game de Radio Towers.
 */
public class RadioManualItem extends Item {
    public RadioManualItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (level.isClientSide) {
            if (!openGuideMe(player)) ClientScreenOpener.openManual();
        }
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide());
    }

    private static boolean openGuideMe(Player player) {
        if (!ModList.get().isLoaded("guideme")) return false;
        try {
            Class<?> proxyClass = Class.forName("guideme.internal.GuideMEProxy");
            Object proxy = proxyClass.getMethod("instance").invoke(null);
            Method openGuide = proxyClass.getMethod("openGuide", Player.class, ResourceLocation.class);
            openGuide.invoke(proxy, player, ResourceLocation.fromNamespaceAndPath("radiotowers", "radio_guide"));
            return true;
        } catch (ReflectiveOperationException | LinkageError e) {
            return false;
        }
    }
}
