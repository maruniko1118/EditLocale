package net.maruniko.editlocale.input;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;

import java.util.Optional;

@FunctionalInterface
public interface HoveredItemResolver {
    Optional<ItemStack> resolve(Screen screen);
}