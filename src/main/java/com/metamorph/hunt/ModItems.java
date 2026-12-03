package com.metamorph.hunt;

import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

public class ModItems {

    public static final Item INGREDIENT_FISH = register("ingredient_fish");
    public static final Item INGREDIENT_ENDERMAN = register("ingredient_enderman");
    public static final Item INGREDIENT_ZOMBIE = register("ingredient_zombie");

    // Загальна заготовка для решти мобів: текстура одна, відрізняється лише назва
    public static final Item INGREDIENT_GENERIC = register("ingredient_generic");

    private static Item register(String name) {
        ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, MetamorphHunt.id(name));
        Item item = new Item(new Item.Properties().setId(key));
        return Registry.register(BuiltInRegistries.ITEM, key, item);
    }

    // Приклад: ModItems.genericFor("Скелет") -> «Інгредієнт: Скелет»
    public static ItemStack genericFor(String mobName) {
        ItemStack stack = new ItemStack(INGREDIENT_GENERIC);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("Інгредієнт: " + mobName));
        return stack;
    }

    public static void initialize() {
        // викликається з MetamorphHunt.onInitialize, щоб предмети зареєструвалися
    }
}
