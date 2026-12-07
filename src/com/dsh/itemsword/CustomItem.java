package com.dsh.itemsword;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 自定义武器模板（来自 items.yml）
 */
public class CustomItem {

    public static class EffectSpec {
        public final PotionEffectType type;
        public final int amplifier;

        public EffectSpec(PotionEffectType type, int amplifier) {
            this.type = type;
            this.amplifier = amplifier;
        }
    }

    public final String id;
    public final Material material;
    public final String name;
    public final List<String> lore = new ArrayList<String>();
    public final Map<String, Integer> attrs = new LinkedHashMap<String, Integer>();
    public final Map<String, Integer> enchants = new LinkedHashMap<String, Integer>();
    public final List<EffectSpec> effects = new ArrayList<EffectSpec>();

    /** 基础攻击力（和淬炼插件的攻击力叠加） */
    public int attackDamage = 0;
    /** 吸血触发概率 0~1 */
    public double lifestealChance = 0;
    /** 每次吸血回复的生命值 */
    public int lifestealHeal = 0;

    /** 命数：初始/上限，0 表示没有命数限制 */
    public boolean livesEnabled = true;
    public int lives = 0;
    public int maxLives = 0;
    /** 绑定：死亡不掉落 */
    public boolean bound = false;
    /** 无法破坏 */
    public boolean unbreakable = false;

    /** 单独覆盖的 Lore 标题与属性行（为空则用全局 lore-format） */
    public String displayHeader = null;
    public List<String> displayLore = null;

    public CustomItem(String id, Material material, String name) {
        this.id = id;
        this.material = material;
        this.name = name;
    }

    public static CustomItem parse(String id, ConfigurationSection s) {
        Material mat = Material.getMaterial(s.getString("material", "DIAMOND_SWORD").toUpperCase());
        if (mat == null) {
            return null;
        }
        CustomItem item = new CustomItem(id, mat, s.getString("name", id));
        item.lore.addAll(s.getStringList("lore"));
        item.attackDamage = s.getInt("attack-damage", 0);
        item.livesEnabled = s.getBoolean("lives-enabled", true);
        item.lives = s.getInt("lives", 0);
        item.maxLives = Math.max(item.lives, s.getInt("max-lives", item.lives));
        // bound-enabled 与 bound 都支持，互相独立于命数开关
        item.bound = s.getBoolean("bound-enabled", s.getBoolean("bound", false));
        item.unbreakable = s.getBoolean("unbreakable", false);
        if (s.contains("display-header")) {
            item.displayHeader = s.getString("display-header");
        }
        if (s.contains("display-lore")) {
            item.displayLore = s.getStringList("display-lore");
        }

        ConfigurationSection attrs = s.getConfigurationSection("attributes");
        if (attrs != null) {
            for (String key : attrs.getKeys(false)) {
                item.attrs.put(key, attrs.getInt(key));
            }
        }

        ConfigurationSection life = s.getConfigurationSection("lifesteal");
        if (life != null) {
            item.lifestealChance = life.getDouble("chance", 0);
            item.lifestealHeal = life.getInt("heal", 0);
        }

        ConfigurationSection ench = s.getConfigurationSection("enchants");
        if (ench != null) {
            for (String key : ench.getKeys(false)) {
                item.enchants.put(key.toUpperCase(), ench.getInt(key));
            }
        }

        for (String raw : s.getStringList("effects")) {
            String[] p = raw.split(":");
            PotionEffectType type = PotionEffectType.getByName(p[0].toUpperCase());
            if (type == null) {
                continue;
            }
            int amp = p.length > 1 ? Integer.parseInt(p[1].trim()) : 0;
            item.effects.add(new EffectSpec(type, amp));
        }
        return item;
    }
}
