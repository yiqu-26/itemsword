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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 自定义物品的生成 / 隐藏数据解析
 *
 * Lore 展示由 LoreFormat（全局）或物品自己的 display-lore 决定，
 * 支持 %占位符% 替换，数值占位符全为 0 的行可自动跳过。
 */
public final class ItemTag {

    public static final String P_ATTACK = "\u00a70#isw-attack:";
    public static final String P_ATTRS = "\u00a70#isw-attrs:";
    public static final String P_LIFE = "\u00a70#isw-life:";
    public static final String P_EFFECT = "\u00a70#isw-effects:";
    public static final String P_ID = "\u00a70#isw-id:";
    public static final String P_LIVES = "\u00a70#isw-lives:";
    public static final String P_BOUND = "\u00a70#isw-bound:";
    public static final String P_UNBREAK = "\u00a70#isw-unbreakable:";

    private static final Pattern PLACEHOLDER = Pattern.compile("%([a-zA-Z0-9\\-]+)%");

    private ItemTag() {
    }

    public static String color(String s) {
        return s == null ? "" : ChatColor.translateAlternateColorCodes('&', s);
    }

    public static String strip(String s) {
        return s == null ? "" : ChatColor.stripColor(s);
    }

    public static ItemStack build(CustomItem tpl, LoreFormat fmt) {
        return build(tpl, fmt, tpl.lives);
    }

    public static ItemStack build(CustomItem tpl, LoreFormat fmt, int currentLives) {
        ItemStack item = new ItemStack(tpl.material, 1);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(color(tpl.name));

        List<String> lore = new ArrayList<String>();
        for (String l : tpl.lore) {
            lore.add(color(l));
        }

        String header = tpl.displayHeader != null ? tpl.displayHeader : fmt.header;
        if (header != null && !header.isEmpty()) {
            lore.add(color(header));
        }
        List<String> templateLines = tpl.displayLore != null ? tpl.displayLore : fmt.lines;
        for (String raw : templateLines) {
            String rendered = render(raw, tpl, currentLives, fmt.skipZeroLines);
            if (rendered != null) {
                lore.add(color(rendered));
            }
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
        lore.add(P_ID + tpl.id);
        if (tpl.livesEnabled && tpl.maxLives > 0) {
            lore.add(P_LIVES + currentLives + "/" + tpl.maxLives);
        }
        if (tpl.bound) {
            lore.add(P_BOUND + "1");
        }
        if (tpl.unbreakable) {
            lore.add(P_UNBREAK + "1");
        }

        meta.setLore(lore);
        for (Map.Entry<String, Integer> e : tpl.enchants.entrySet()) {
            Enchantment en = Enchantment.getByName(e.getKey());
            if (en != null) {
                meta.addEnchant(en, e.getValue(), true);
            }
        }
        if (tpl.unbreakable) {
            try {
                meta.spigot().setUnbreakable(true);
            } catch (Throwable ignored) {
            }
        }
        item.setItemMeta(meta);
        return item;
    }

    /** 渲染一行 Lore；skipZero 为 true 时，全 0 数值行或空值行会被跳过 */
    private static String render(String raw, CustomItem tpl, int lives, boolean skipZero) {
        Matcher m = PLACEHOLDER.matcher(raw);
        StringBuilder out = new StringBuilder();
        int last = 0;
        boolean hasNumeric = false;
        boolean allZero = true;
        boolean empty = false;
        while (m.find()) {
            out.append(raw, last, m.start());
            String key = m.group(1);
            String value = valueOf(key, tpl, lives);
            if (value == null) {
                out.append(m.group(0));
            } else {
                out.append(value);
                if (isNumeric(key)) {
                    hasNumeric = true;
                    if (!"0".equals(value)) {
                        allZero = false;
                    }
                } else if (value.isEmpty()) {
                    empty = true;
                }
            }
            last = m.end();
        }
        out.append(raw.substring(last));
        if (skipZero && ((hasNumeric && allZero) || empty)) {
            return null;
        }
        return out.toString().replace("+-", "-");
    }

    private static boolean isNumeric(String key) {
        return key.equals("base-attack") || key.equals("attack-damage") || key.equals("crit-chance")
                || key.equals("crit-damage") || key.equals("max-health") || key.equals("armor")
                || key.equals("defense") || key.equals("movement-speed")
                || key.equals("lifesteal-chance") || key.equals("lifesteal-heal")
                || key.equals("lives") || key.equals("max-lives");
    }

    private static String valueOf(String key, CustomItem tpl, int lives) {
        if (key.equals("base-attack")) {
            return String.valueOf(tpl.attackDamage);
        }
        if (key.equals("attack-damage")) {
            Integer v = tpl.attrs.get("attack-damage");
            return String.valueOf(tpl.attackDamage + (v == null ? 0 : v));
        }
        if (key.equals("lifesteal-chance")) {
            return String.valueOf((int) Math.round(tpl.lifestealChance * 100));
        }
        if (key.equals("lifesteal-heal")) {
            return String.valueOf(tpl.lifestealHeal);
        }
        if (key.equals("lives")) {
            return tpl.livesEnabled && tpl.maxLives > 0 ? String.valueOf(lives) : "0";
        }
        if (key.equals("max-lives")) {
            return tpl.livesEnabled ? String.valueOf(tpl.maxLives) : "0";
        }
        if (key.equals("bound")) {
            return tpl.bound ? "&a已绑定（死亡不掉落）" : "";
        }
        if (key.equals("unbreakable")) {
            return tpl.unbreakable ? "&a无法破坏" : "";
        }
        if (key.equals("effects")) {
            return effectsText(tpl);
        }
        if (key.equals("name")) {
            return strip(color(tpl.name));
        }
        if (key.equals("id")) {
            return tpl.id;
        }
        if (tpl.attrs.containsKey(key)) {
            return String.valueOf(tpl.attrs.get(key));
        }
        if (key.equals("crit-chance") || key.equals("crit-damage") || key.equals("max-health")
                || key.equals("armor") || key.equals("defense") || key.equals("movement-speed")) {
            return "0";
        }
        return null;
    }

    private static String effectsText(CustomItem tpl) {
        if (tpl.effects.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (CustomItem.EffectSpec e : tpl.effects) {
            if (sb.length() > 0) {
                sb.append("&7, ");
            }
            sb.append("&b").append(displayEffect(e.type)).append(" ").append(roman(e.amplifier + 1));
        }
        return sb.toString();
    }

    private static String displayEffect(PotionEffectType type) {
        String n = type.getName();
        Map<String, String> cn = new LinkedHashMap<String, String>();
        cn.put("SPEED", "速度");
        cn.put("SLOW", "缓慢");
        cn.put("FAST_DIGGING", "急迫");
        cn.put("SLOW_DIGGING", "挖掘疲劳");
        cn.put("INCREASE_DAMAGE", "力量");
        cn.put("HEAL", "瞬间治疗");
        cn.put("HARM", "瞬间伤害");
        cn.put("JUMP", "跳跃提升");
        cn.put("CONFUSION", "反胃");
        cn.put("REGENERATION", "生命恢复");
        cn.put("DAMAGE_RESISTANCE", "抗性提升");
        cn.put("FIRE_RESISTANCE", "抗火");
        cn.put("WATER_BREATHING", "水下呼吸");
        cn.put("INVISIBILITY", "隐身");
        cn.put("BLINDNESS", "失明");
        cn.put("NIGHT_VISION", "夜视");
        cn.put("HUNGER", "饥饿");
        cn.put("WEAKNESS", "虚弱");
        cn.put("POISON", "中毒");
        cn.put("WITHER", "凋零");
        cn.put("HEALTH_BOOST", "生命提升");
        cn.put("ABSORPTION", "伤害吸收");
        cn.put("SATURATION", "饱和");
        return cn.containsKey(n) ? cn.get(n) : n;
    }

    private static String roman(int n) {
        String[] r = {"I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
        return n >= 1 && n <= 10 ? r[n - 1] : String.valueOf(n);
    }

    public static class Data {
        public String id = null;
        public int attack = 0;
        public final Map<String, Integer> attrs = new LinkedHashMap<String, Integer>();
        public double lifeChance = 0;
        public int lifeHeal = 0;
        public int lives = 0;
        public int maxLives = 0;
        public boolean bound = false;
        public boolean unbreakable = false;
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
            } else if (line.startsWith(P_ID)) {
                d = d == null ? new Data() : d;
                d.id = strip(line.substring(P_ID.length())).trim();
            } else if (line.startsWith(P_LIVES)) {
                d = d == null ? new Data() : d;
                String raw = strip(line.substring(P_LIVES.length())).trim();
                String[] p = raw.split("/");
                if (p.length >= 2) {
                    try {
                        d.lives = Integer.parseInt(p[0]);
                        d.maxLives = Integer.parseInt(p[1]);
                    } catch (NumberFormatException ignored) {
                    }
                }
            } else if (line.startsWith(P_BOUND)) {
                d = d == null ? new Data() : d;
                d.bound = true;
            } else if (line.startsWith(P_UNBREAK)) {
                d = d == null ? new Data() : d;
                d.unbreakable = true;
            }
        }
        return d;
    }
}
