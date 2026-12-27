package com.icy.soup.kit;

import com.icy.soup.ability.Ability;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class Kit {

    public final String id;
    public String name;
    public String motto;
    public String description;
    public String permission;
    /** Credits, 0 = nothing to buy. */
    public long price;
    public String rarity;
    public List<Ability> abilities;
    public ItemStack icon;
    public ItemStack helmet;
    public ItemStack chestplate;
    public ItemStack leggings;
    public ItemStack boots;
    public List<ItemStack> items;
    public List<PotionEffect> effects;
    public boolean fillSoup;
    /** Text in the Kit Selector for each state, made when it is first needed. */
    final Map<String, List<String>> lore = new HashMap<>();

    public Kit(String id) {
        this.id = id;
    }
}
