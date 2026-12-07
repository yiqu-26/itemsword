package com.dsh.itemsword;

import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 自定义物品的生成 / 隐藏数据解析
 */
public final class ItemTag {

    public static final String P_ATTACK = "\u00a70#isw-attack:";
    public static final String P_ATTRS = "\u00a70#isw-attrs:";
    public static final String P_LIFE = "\u00a70#isw-life:";
    public static final String P_EFFECT = "\u00a70#isw-effects:";

    private ItemTag() {
    }

    public static String color(String s) {
        return s == null ? "" : ChatColor.translateAlternateColorCodes('&', s);
    }

    public static String strip(String s) {
        return s == null ? "" : ChatColor.stripColor(s);
    }

    private static final Map<String, String> CN = new LinkedHashMap<String, String>();

    static {
        CN.put("attack-damage", "攻击力");
        CN.put("crit-chance", "暴击几率");
        CN.put("crit-damage", "暴击伤害");
        CN.put("max-health", "生命上限");
        CN.put("armor", "护甲值");
        CN.put("defense", "防御力");
        CN.put("movement-speed", "移动速度");
    }

    public static ItemStack build(CustomItem tpl) {
        ItemStack item = new ItemStack(tpl.material, 1);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(color(tpl.name));
        List<String> lore = new ArrayList<String>();
        for (String l : tpl.lore) {
            lore.add(color(l));
        }
        lore.add(color("&6[武器属性]"));
        if (tpl.attackDamage != 0) {
            lore.add(color("&7基础攻击力: &c+" + tpl.attackDamage));
        }
        for (Map.Entry<String, Integer> e : tpl.attrs.entrySet()) {
            String cn = CN.containsKey(e.getKey()) ? CN.get(e.getKey()) : e.getKey();
            boolean pct = e.getKey().endsWith("chance") || e.getKey().equals("defense")
                    || e.getKey().equals("movement-speed") || e.getKey().equals("crit-damage");
            lore.add(color("&7" + cn + ": &c+" + e.getValue() + (pct ? "%" : "")));
        }
        if (tpl.lifestealChance > 0 && tpl.lifestealHeal > 0) {
            lore.add(color("&7吸血: &c" + (int) Math.round(tpl.lifestealChance * 100) + "% 概率回复 "
                    + tpl.lifestealHeal + " 点生命"));
        }
        if (!tpl.effects.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (CustomItem.EffectSpec e : tpl.effects) {
                if (sb.length() > 0) {
                    sb.append("&7, ");
                }
                sb.append("&b").append(e.type.getName()).append(" ").append(roman(e.amplifier + 1));
            }
            lore.add(color("&7穿戴效果: " + sb));
        }
        StringBuilder attrs = new StringBuilder();
        for (Map.Entry<String, Integer> e : tpl.attrs.entrySet()) {
            if (attrs.length() > 0) {
                attrs.append(',');
            }
            attrs.append(e.getKey()).append(':').append(e.getValue());
        }
        StringBuilder effects = new StringBuilder();
        for (CustomItem.EffectSpec e : tpl.effects) {
            if (effects.length() > 0) {
                effects.append(',');
            }
            effects.append(e.type.getName()).append(':').append(e.amplifier);
        }
        lore.add(P_ATTACK + tpl.attackDamage);
        lore.add(P_ATTRS + attrs);
        lore.add(P_LIFE + (int) Math.round(tpl.lifestealChance * 100) + ":" + tpl.lifestealHeal);
        lore.add(P_EFFECT + effects);
        meta.setLore(lore);
        for (Map.Entry<String, Integer> e : tpl.enchants.entrySet()) {
            Enchantment en = Enchantment.getByName(e.getKey());
            if (en != null) {
                meta.addEnchant(en, e.getValue(), true);
            }
        }
        item.setItemMeta(meta);
        return item;
    }

    public static class Data {
        public int attack = 0;
        public final Map<String, Integer> attrs = new LinkedHashMap<String, Integer>();
        public double lifeChance = 0;
        public int lifeHeal = 0;
        public final List<CustomItem.EffectSpec> effects = new ArrayList<CustomItem.EffectSpec>();
    }

    public static Data parse(ItemStack item) {
        if (item == null || item.getType() == Material.AIR) {
            return null;
        }
        ItemMeta meta = item.getItemMeta();
        if (meta == null || !meta.hasLore()) {
            return null;
        }
        Data d = null;
        for (String line : meta.getLore()) {
            if (line == null) {
                continue;
            }
            if (line.startsWith(P_ATTACK)) {
                d = d == null ? new Data() : d;
                try {
                    d.attack = Integer.parseInt(strip(line.substring(P_ATTACK.length())).trim());
                } catch (NumberFormatException ignored) {
                }
            } else if (line.startsWith(P_ATTRS)) {
                d = d == null ? new Data() : d;
                String raw = strip(line.substring(P_ATTRS.length())).trim();
                if (!raw.isEmpty()) {
                    for (String pair : raw.split(",")) {
                        int idx = pair.indexOf(':');
                        if (idx > 0) {
                            try {
                                d.attrs.put(pair.substring(0, idx), Integer.parseInt(pair.substring(idx + 1)));
                            } catch (NumberFormatException ignored) {
                            }
                        }
                    }
                }
            } else if (line.startsWith(P_LIFE)) {
                d = d == null ? new Data() : d;
                String raw = strip(line.substring(P_LIFE.length())).trim();
                String[] p = raw.split(":");
                if (p.length >= 2) {
                    try {
                        d.lifeChance = Integer.parseInt(p[0]) / 100.0;
                        d.lifeHeal = Integer.parseInt(p[1]);
                    } catch (NumberFormatException ignored) {
                    }
                }
            } else if (line.startsWith(P_EFFECT)) {
                d = d == null ? new Data() : d;
                String raw = strip(line.substring(P_EFFECT.length())).trim();
                if (!raw.isEmpty()) {
                    for (String pair : raw.split(",")) {
                        String[] p = pair.split(":");
                        PotionEffectType type = PotionEffectType.getByName(p[0]);
                        if (type != null && p.length > 1) {
                            try {
                                d.effects.add(new CustomItem.EffectSpec(type, Integer.parseInt(p[1])));
                            } catch (NumberFormatException ignored) {
                            }
                        }
                    }
                }
            }
        }
        return d;
    }

    private static String roman(int n) {
        String[] r = {"I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
        return n >= 1 && n <= 10 ? r[n - 1] : String.valueOf(n);
    }
}
