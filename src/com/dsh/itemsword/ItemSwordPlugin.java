package com.dsh.itemsword;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * ItemSword - 自定义武器/物品插件
 * 自定义基础攻击力（与 Refine 淬炼属性叠加）、吸血、药水效果、超等级附魔
 */
public class ItemSwordPlugin extends JavaPlugin implements CommandExecutor, TabCompleter {

    private final Map<String, CustomItem> items = new LinkedHashMap<String, CustomItem>();
    private final LoreFormat loreFormat = new LoreFormat();
    private BukkitTask effectTask;
    private BukkitTask statTask;

    @Override
    public void onEnable() {
        copyResource("items.yml");
        loadItems();
        getServer().getPluginManager().registerEvents(new CombatListener(this), this);
        getCommand("isw").setExecutor(this);
        getCommand("isw").setTabCompleter(this);

        // 每秒刷新药水效果与生命/移速
        effectTask = Bukkit.getScheduler().runTaskTimer(this, new Runnable() {
            @Override
            public void run() {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    applyEffects(p);
                    applyStats(p);
                }
            }
        }, 20L, 20L);
        getLogger().info("ItemSword enabled: " + items.size() + " items");
    }

    @Override
    public void onDisable() {
        if (effectTask != null) {
            effectTask.cancel();
        }
    }

    private void copyResource(String name) {
        File f = new File(getDataFolder(), name);
        if (f.exists()) {
            return;
        }
        java.io.InputStream in = getResource(name);
        if (in == null) {
            return;
        }
        try {
            getDataFolder().mkdirs();
            java.nio.file.Files.copy(in, f.toPath());
            in.close();
        } catch (Exception e) {
            getLogger().warning("无法写出默认配置 " + name);
        }
    }

    public void loadItems() {
        items.clear();
        File f = new File(getDataFolder(), "items.yml");
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(new InputStreamReader(new java.io.FileInputStream(f), StandardCharsets.UTF_8));
        } catch (Exception e) {
            getLogger().warning("读取 items.yml 失败: " + e.getMessage());
        }
        ConfigurationSection sec = yaml.getConfigurationSection("items");
        if (sec == null) {
            return;
        }
        for (String id : sec.getKeys(false)) {
            ConfigurationSection s = sec.getConfigurationSection(id);
            if (s == null) {
                continue;
            }
            CustomItem item = CustomItem.parse(id, s);
            if (item != null) {
                items.put(id.toLowerCase(), item);
            }
        }
        loadLoreFormat(yaml);
        getLogger().info("已加载 " + items.size() + " 个自定义物品");
    }

    private void loadLoreFormat(YamlConfiguration yaml) {
        loreFormat.header = yaml.getString("lore-format.header", "&6[武器属性]");
        loreFormat.skipZeroLines = yaml.getBoolean("lore-format.skip-zero-lines", true);
        loreFormat.lines.clear();
        loreFormat.lines.addAll(yaml.getStringList("lore-format.lines"));
        if (loreFormat.lines.isEmpty()) {
            loreFormat.lines.add("&7基础攻击力: &c+%base-attack%");
            loreFormat.lines.add("&7攻击力: &c+%attack-damage%");
            loreFormat.lines.add("&7暴击几率: &c+%crit-chance%%");
            loreFormat.lines.add("&7暴击伤害: &c+%crit-damage%%");
            loreFormat.lines.add("&7生命上限: &c+%max-health%");
            loreFormat.lines.add("&7护甲值: &c+%armor%");
            loreFormat.lines.add("&7防御力: &c+%defense%%");
            loreFormat.lines.add("&7移动速度: &c+%movement-speed%%");
            loreFormat.lines.add("&7吸血: &c%lifesteal-chance%% &7概率回复 &c%lifesteal-heal% &7点");
            loreFormat.lines.add("&7穿戴效果: &b%effects%");
        }
    }

    public Map<String, CustomItem> getItems() {
        return items;
    }

    // ---------------- 属性 ----------------

    public Map<String, Integer> refineTotals(Player player) {
        try {
            Plugin refine = Bukkit.getPluginManager().getPlugin("Refine");
            if (refine == null) {
                return Collections.emptyMap();
            }
            Object listener = refine.getClass().getMethod("getEquipmentListener").invoke(refine);
            Object totals = listener.getClass().getMethod("totals", Player.class).invoke(listener, player);
            if (totals instanceof Map) {
                return (Map<String, Integer>) totals;
            }
        } catch (Throwable ignored) {
        }
        return Collections.emptyMap();
    }

    /** 玩家身上（手持 + 四件护甲）自定义物品的属性合计 */
    public Map<String, Integer> ownTotals(Player player) {
        Map<String, Integer> sum = new LinkedHashMap<String, Integer>();
        addItem(sum, player.getItemInHand());
        for (ItemStack armor : player.getInventory().getArmorContents()) {
            addItem(sum, armor);
        }
        return sum;
    }

    private void addItem(Map<String, Integer> sum, ItemStack item) {
        ItemTag.Data d = ItemTag.parse(item);
        if (d == null) {
            return;
        }
        for (Map.Entry<String, Integer> e : d.attrs.entrySet()) {
            Integer old = sum.get(e.getKey());
            sum.put(e.getKey(), (old == null ? 0 : old) + e.getValue());
        }
    }

    public void applyStats(Player player) {
        Map<String, Integer> own = ownTotals(player);
        Map<String, Integer> ref = refineTotals(player);
        double maxHealth = 20.0 + get(own, "max-health") + get(ref, "max-health");
        if (player.getMaxHealth() != maxHealth) {
            player.setMaxHealth(maxHealth);
        }
        if (player.getHealth() > maxHealth) {
            player.setHealth(maxHealth);
        }
        float speed = (float) (0.2 * (1.0 + (get(own, "movement-speed") + get(ref, "movement-speed")) / 100.0));
        if (speed > 1.0f) {
            speed = 1.0f;
        }
        if (Math.abs(player.getWalkSpeed() - speed) > 0.0001) {
            player.setWalkSpeed(speed);
        }
    }

    private int get(Map<String, Integer> map, String key) {
        Integer v = map.get(key);
        return v == null ? 0 : v;
    }

    /** 给手持/穿戴的自定义物品挂上药水效果 */
    public void applyEffects(Player player) {
        List<ItemStack> gear = new ArrayList<ItemStack>();
        gear.add(player.getItemInHand());
        for (ItemStack armor : player.getInventory().getArmorContents()) {
            gear.add(armor);
        }
        for (ItemStack item : gear) {
            ItemTag.Data d = ItemTag.parse(item);
            if (d == null) {
                continue;
            }
            for (CustomItem.EffectSpec spec : d.effects) {
                if (spec.type.isInstant()) {
                    continue;
                }
                PotionEffect current = null;
                for (PotionEffect pe : player.getActivePotionEffects()) {
                    if (pe.getType().equals(spec.type)) {
                        current = pe;
                        break;
                    }
                }
                if (current != null && current.getAmplifier() >= spec.amplifier && current.getDuration() > 100) {
                    continue;
                }
                player.addPotionEffect(new PotionEffect(spec.type, 300, spec.amplifier, true), true);
            }
        }
    }

    // ---------------- 指令 ----------------

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!command.getName().equalsIgnoreCase("isw")) {
            return false;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            sender.sendMessage(color("&8&m--------------------------------"));
            sender.sendMessage(color("&6&lItemSword &7自定义物品"));
            sender.sendMessage(color("&e/isw help &7- 显示帮助"));
            sender.sendMessage(color("&e/isw list &7- 列出所有自定义物品"));
            sender.sendMessage(color("&e/isw give <玩家> <物品id> [数量] &7- 给予自定义物品"));
            sender.sendMessage(color("&e/isw reload &7- 重载 items.yml"));
            sender.sendMessage(color("&7除 help 外都需要 OP 权限"));
            sender.sendMessage(color("&8&m--------------------------------"));
            return true;
        }
        if (!sender.isOp() && !sender.hasPermission("itemsword.admin")) {
            sender.sendMessage(color("&c你没有权限"));
            return true;
        }
        String sub = args[0].toLowerCase();
        if (sub.equals("reload")) {
            loadItems();
            sender.sendMessage(color("&a已重载，共 " + items.size() + " 个物品"));
            return true;
        }
        if (sub.equals("list")) {
            sender.sendMessage(color("&e自定义物品列表:"));
            for (CustomItem it : items.values()) {
                sender.sendMessage(color("  &7- &f" + it.id + " &7(" + ItemTag.strip(ItemTag.color(it.name))
                        + "&7) 攻击力 " + it.attackDamage));
            }
            return true;
        }
        if (sub.equals("give")) {
            if (args.length < 3) {
                sender.sendMessage(color("&e用法: /isw give <玩家> <物品id> [数量]"));
                return true;
            }
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage(color("&c找不到玩家"));
                return true;
            }
            CustomItem tpl = items.get(args[2].toLowerCase());
            if (tpl == null) {
                sender.sendMessage(color("&c没有这个物品 id，用 /isw list 查看"));
                return true;
            }
            int amount = 1;
            if (args.length >= 4) {
                try {
                    amount = Math.max(1, Math.min(64, Integer.parseInt(args[3])));
                } catch (NumberFormatException ignored) {
                }
            }
            for (int i = 0; i < amount; i++) {
                ItemStack item = ItemTag.build(tpl, loreFormat);
                if (target.getInventory().firstEmpty() == -1) {
                    target.getWorld().dropItemNaturally(target.getLocation(), item);
                } else {
                    target.getInventory().addItem(item);
                }
            }
            sender.sendMessage(color("&a已给予 &f" + target.getName() + " &a" + amount + " 个 &f" + tpl.id));
            return true;
        }
        sender.sendMessage(color("&c未知子命令，/isw help"));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<String>();
        if (args.length == 1) {
            out.add("help");
            if (sender.isOp() || sender.hasPermission("itemsword.admin")) {
                out.addAll(java.util.Arrays.asList("list", "give", "reload"));
            }
            return filter(out, args[0]);
        }
        if (!(sender.isOp() || sender.hasPermission("itemsword.admin"))) {
            return out;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("give")) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                out.add(p.getName());
            }
            return filter(out, args[1]);
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("give")) {
            out.addAll(items.keySet());
            return filter(out, args[2]);
        }
        if (args.length == 4 && args[0].equalsIgnoreCase("give")) {
            out.addAll(java.util.Arrays.asList("1", "5", "10", "32", "64"));
            return filter(out, args[3]);
        }
        return out;
    }

    private List<String> filter(List<String> list, String prefix) {
        List<String> out = new ArrayList<String>();
        String p = prefix == null ? "" : prefix.toLowerCase();
        for (String s : list) {
            if (s.toLowerCase().startsWith(p)) {
                out.add(s);
            }
        }
        return out;
    }

    private String color(String s) {
        return ItemTag.color(s);
    }
}
