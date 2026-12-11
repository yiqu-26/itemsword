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
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * ItemSword - 自定义武器/物品插件
 * 自定义基础攻击力（与 Refine 淬炼属性叠加）、吸血、药水效果、超等级附魔
 */
public class ItemSwordPlugin extends JavaPlugin implements CommandExecutor, TabCompleter, Listener {

    private final Map<String, CustomItem> items = new LinkedHashMap<String, CustomItem>();
    private final LoreFormat loreFormat = new LoreFormat();
    /** 死亡时保留的绑定物品（复活后归还） */
    private final Map<UUID, List<ItemStack>> keptItems = new LinkedHashMap<UUID, List<ItemStack>>();
    /** 超过两排心的额外生命池：真实血量固定 40（两排心），装备多出来的生命进这里 */
    private final Map<UUID, Double> virtualHp = new LinkedHashMap<UUID, Double>();
    private final Map<UUID, Double> bonusMax = new LinkedHashMap<UUID, Double>();
    private final Map<UUID, double[]> pendingAbsorb = new LinkedHashMap<UUID, double[]>();
    public static final double BASE_MAX_HEALTH = 40.0;
    private BukkitTask effectTask;
    /** 记录每个玩家被本插件挂上的药水效果（类型 -> 等级），切换装备时用于立即移除 */
    private final Map<UUID, Map<PotionEffectType, Integer>> appliedEffects = new LinkedHashMap<UUID, Map<PotionEffectType, Integer>>();
    private BukkitTask statTask;

    @Override
    public void onEnable() {
        copyResource("items.yml");
        loadItems();
        getServer().getPluginManager().registerEvents(new CombatListener(this), this);
        getServer().getPluginManager().registerEvents(this, this);
        getCommand("isw").setExecutor(this);
        getCommand("isw").setTabCompleter(this);

        // 每 5 tick 同步一次药水效果（切换手持/装备会立即生效），生命/移速每秒刷新
        effectTask = Bukkit.getScheduler().runTaskTimer(this, new Runnable() {
            int tick = 0;

            @Override
            public void run() {
                tick += 5;
                for (Player p : Bukkit.getOnlinePlayers()) {
                    applyEffects(p);
                    if (tick % 20 == 0) {
                        applyStats(p);
                        regenVirtual(p);
                    }
                }
            }
        }, 5L, 5L);

        // 每 tick 把"被池子吃掉的血"补回来（保留原版受击动画，又不会真的掉血）
        Bukkit.getScheduler().runTaskTimer(this, new Runnable() {
            @Override
            public void run() {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    postDamageAbsorb(p);
                }
            }
        }, 1L, 1L);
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
            loreFormat.lines.add("&7命数: &c%lives%&7/&c%max-lives%");
            loreFormat.lines.add("%bound%");
            loreFormat.lines.add("%unbreakable%");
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
        double total = 20.0 + get(own, "max-health") + get(ref, "max-health");
        double bonus = Math.max(0.0, total - BASE_MAX_HEALTH);

        if (player.getMaxHealth() != BASE_MAX_HEALTH) {
            player.setMaxHealth(BASE_MAX_HEALTH);
        }
        if (player.getHealth() > BASE_MAX_HEALTH) {
            player.setHealth(BASE_MAX_HEALTH);
        }
        UUID id = player.getUniqueId();
        Double cur = virtualHp.get(id);
        if (cur == null) {
            virtualHp.put(id, bonus);
        } else {
            virtualHp.put(id, Math.min(cur, bonus));
        }
        bonusMax.put(id, bonus);

        float speed = (float) (0.2 * (1.0 + (get(own, "movement-speed") + get(ref, "movement-speed")) / 100.0));
        if (speed > 1.0f) {
            speed = 1.0f;
        }
        if (Math.abs(player.getWalkSpeed() - speed) > 0.0001) {
            player.setWalkSpeed(speed);
        }
    }

    public double getVirtual(Player player) {
        Double v = virtualHp.get(player.getUniqueId());
        return v == null ? 0 : v;
    }

    public double getBonusMax(Player player) {
        Double v = bonusMax.get(player.getUniqueId());
        return v == null ? 0 : v;
    }

    public void setVirtual(Player player, double value) {
        virtualHp.put(player.getUniqueId(), Math.max(0, value));
    }

    public double totalMax(Player player) {
        return BASE_MAX_HEALTH + getBonusMax(player);
    }

    public double totalHealth(Player player) {
        return player.getHealth() + getVirtual(player);
    }

    /** 回血时超出真实上限的部分灌进池子 */
    @EventHandler(priority = org.bukkit.event.EventPriority.MONITOR, ignoreCancelled = true)
    public void onRegain(org.bukkit.event.entity.EntityRegainHealthEvent event) {
        if (!(event.getEntity() instanceof Player)) {
            return;
        }
        Player player = (Player) event.getEntity();
        double pool = getVirtual(player);
        double bonus = getBonusMax(player);
        if (pool >= bonus) {
            return;
        }
        double after = player.getHealth() + event.getAmount();
        if (after > BASE_MAX_HEALTH) {
            double overflow = Math.min(after - BASE_MAX_HEALTH, bonus - pool);
            if (overflow > 0) {
                setVirtual(player, pool + overflow);
            }
        }
    }

    /** 受伤时先让血正常掉（保留受击动画），下一 tick 再从池子把被吃掉的部分补回来 */
    @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(org.bukkit.event.entity.EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player)) {
            return;
        }
        Player player = (Player) event.getEntity();
        if (event.getCause() == org.bukkit.event.entity.EntityDamageEvent.DamageCause.STARVATION) {
            return;
        }
        double pool = getVirtual(player);
        if (pool <= 0) {
            return;
        }
        double health = player.getHealth();
        // 用最终伤害(已经算上淬炼/ItemSword 的护甲、防御减伤)，不是原始伤害
        double baseDamage = event.getDamage();
        double damage = event.getFinalDamage();
        if (damage <= 0 || baseDamage <= 0) {
            return;
        }
        // 伤害 >= 真实血量 + 池子总量：不保命，直接按原版吃满伤害（高伤害武器该秒就秒）
        double total = health + pool;
        if (damage >= total) {
            return;
        }
        // 没超过总量：保证不会被打死，超出剩余血量的部分由池子顶掉
        double cap = Math.max(0.0, health - 0.5);
        if (damage > cap) {
            double absorb = Math.min(pool, damage - cap);
            pool -= absorb;
            setVirtual(player, pool);
            double remaining = damage - absorb;
            // 按比例换算回基础伤害，保留护甲/防御/抗性等减伤
            event.setDamage(baseDamage * (remaining / damage));
        }
        pendingAbsorb.put(player.getUniqueId(), new double[]{health, pool});
    }

    private void postDamageAbsorb(Player player) {
        double[] data = pendingAbsorb.remove(player.getUniqueId());
        if (data == null || player.isDead()) {
            return;
        }
        double before = data[0];
        double pool = getVirtual(player);
        double lost = before - player.getHealth();
        if (lost <= 0) {
            return;
        }
        double absorb = Math.min(pool, lost);
        if (absorb <= 0) {
            return;
        }
        player.setHealth(Math.min(BASE_MAX_HEALTH, player.getHealth() + absorb));
        setVirtual(player, pool - absorb);
    }

    /** 吃饱且真实血量满时，池子每秒回 1 点 */
    private void regenVirtual(Player player) {
        double bonus = getBonusMax(player);
        double cur = getVirtual(player);
        if (bonus > cur && player.getHealth() >= BASE_MAX_HEALTH && player.getFoodLevel() >= 18) {
            setVirtual(player, Math.min(bonus, cur + 1));
        }
    }

    private int get(Map<String, Integer> map, String key) {
        Integer v = map.get(key);
        return v == null ? 0 : v;
    }

    /**
     * 只保留当前手持/穿戴物品提供的药水效果：
     * 切换掉装备后，立即移除由本插件挂上的旧效果
     */
    public void applyEffects(Player player) {
        Map<PotionEffectType, Integer> desired = new LinkedHashMap<PotionEffectType, Integer>();
        for (ItemStack item : allGear(player)) {
            ItemTag.Data d = ItemTag.parse(item);
            if (d == null) {
                continue;
            }
            for (CustomItem.EffectSpec spec : d.effects) {
                if (spec.type.isInstant()) {
                    continue;
                }
                Integer old = desired.get(spec.type);
                if (old == null || spec.amplifier > old) {
                    desired.put(spec.type, spec.amplifier);
                }
            }
        }

        Map<PotionEffectType, Integer> prev = appliedEffects.get(player.getUniqueId());
        if (prev != null) {
            for (Map.Entry<PotionEffectType, Integer> e : prev.entrySet()) {
                if (desired.containsKey(e.getKey())) {
                    continue;
                }
                for (PotionEffect active : player.getActivePotionEffects()) {
                    if (active.getType().equals(e.getKey()) && active.getAmplifier() == e.getValue()
                            && active.getDuration() <= 80) {
                        player.removePotionEffect(e.getKey());
                        break;
                    }
                }
            }
        }

        for (Map.Entry<PotionEffectType, Integer> e : desired.entrySet()) {
            PotionEffect current = null;
            for (PotionEffect pe : player.getActivePotionEffects()) {
                if (pe.getType().equals(e.getKey())) {
                    current = pe;
                    break;
                }
            }
            if (current != null && current.getAmplifier() >= e.getValue() && current.getDuration() > 40) {
                continue;
            }
            player.addPotionEffect(new PotionEffect(e.getKey(), 60, e.getValue(), true), true);
        }
        appliedEffects.put(player.getUniqueId(), desired);
    }

    private List<ItemStack> allGear(Player player) {
        List<ItemStack> list = new ArrayList<ItemStack>();
        list.add(player.getItemInHand());
        for (ItemStack armor : player.getInventory().getArmorContents()) {
            list.add(armor);
        }
        return list;
    }

    @EventHandler
    public void onHeld(PlayerItemHeldEvent event) {
        final Player player = event.getPlayer();
        Bukkit.getScheduler().runTask(this, new Runnable() {
            @Override
            public void run() {
                applyEffects(player);
            }
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        appliedEffects.remove(event.getPlayer().getUniqueId());
    }

    /** 修复手持物品命数：+amount，不超过上限 */
    private boolean repair(CommandSender sender, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(color("&c只有玩家能使用"));
            return true;
        }
        Player player = (Player) sender;
        if (args.length < 2) {
            sender.sendMessage(color("&e用法: /isw repair <数量>"));
            return true;
        }
        int amount;
        try {
            amount = Integer.parseInt(args[1]);
        } catch (NumberFormatException e) {
            sender.sendMessage(color("&c数量必须是数字"));
            return true;
        }
        ItemStack hand = player.getItemInHand();
        ItemTag.Data data = ItemTag.parse(hand);
        if (data == null || data.maxLives <= 0) {
            sender.sendMessage(color("&c手持物品没有命数设定"));
            return true;
        }
        CustomItem tpl = items.get(data.id == null ? "" : data.id.toLowerCase());
        if (tpl == null) {
            sender.sendMessage(color("&c找不到该物品的配置（items.yml）"));
            return true;
        }
        int newLives = Math.min(tpl.maxLives, data.lives + Math.max(0, amount));
        ItemStack rebuilt = ItemTag.build(tpl, loreFormat, newLives);
        player.setItemInHand(rebuilt);
        sender.sendMessage(color("&a已修复 &f" + tpl.id + " &a命数: &e" + data.lives + " &7-> &e" + newLives
                + " &7(上限 " + tpl.maxLives + ")"));
        return true;
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        String keepInv = player.getWorld().getGameRuleValue("keepInventory");
        if (keepInv != null && keepInv.equalsIgnoreCase("true")) {
            // 保留物品：直接改背包里的物品命数
            ItemStack[] contents = player.getInventory().getContents();
            for (int i = 0; i < contents.length; i++) {
                ItemStack updated = decrementLives(player, contents[i]);
                contents[i] = updated;
            }
            player.getInventory().setContents(contents);
            return;
        }

        List<ItemStack> newDrops = new ArrayList<ItemStack>();
        List<ItemStack> kept = new ArrayList<ItemStack>();
        for (ItemStack drop : event.getDrops()) {
            ItemTag.Data data = ItemTag.parse(drop);
            if (data == null) {
                newDrops.add(drop);
                continue;
            }
            ItemStack updated = decrementLives(player, drop);
            if (updated == null) {
                continue; // 命数耗尽，已销毁
            }
            if (data.bound) {
                kept.add(updated);
            } else {
                newDrops.add(updated);
            }
        }
        event.getDrops().clear();
        event.getDrops().addAll(newDrops);
        if (!kept.isEmpty()) {
            keptItems.put(player.getUniqueId(), kept);
        }
    }

    /** 命数 -1，返回更新后的物品；命数耗尽返回 null（销毁） */
    private ItemStack decrementLives(Player player, ItemStack item) {
        ItemTag.Data data = ItemTag.parse(item);
        if (data == null || data.maxLives <= 0) {
            return item;
        }
        int lives = data.lives - 1;
        if (lives <= 0) {
            player.sendMessage(color("&c你的 &f" + (data.id == null ? "物品" : data.id) + " &c命数耗尽，已损毁"));
            return null;
        }
        CustomItem tpl = items.get(data.id == null ? "" : data.id.toLowerCase());
        if (tpl == null) {
            return item;
        }
        player.sendMessage(color("&7你的 &f" + tpl.id + " &7命数 -1，剩余 &c" + lives + "&7/&c" + data.maxLives));
        return ItemTag.build(tpl, loreFormat, lives);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        List<ItemStack> kept = keptItems.remove(event.getPlayer().getUniqueId());
        if (kept == null) {
            return;
        }
        for (ItemStack item : kept) {
            if (event.getPlayer().getInventory().firstEmpty() == -1) {
                event.getPlayer().getWorld().dropItemNaturally(event.getPlayer().getLocation(), item);
            } else {
                event.getPlayer().getInventory().addItem(item);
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
            sender.sendMessage(color("&e/isw repair <数量> &7- 修复手持物品的命数"));
            sender.sendMessage(color("&e/isw debug <id> &7- 打印生成物品的 Lore（调试）"));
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
        if (sub.equals("debug")) {
            if (args.length < 2) {
                sender.sendMessage(color("&e用法: /isw debug <物品id>"));
                return true;
            }
            CustomItem tpl = items.get(args[1].toLowerCase());
            if (tpl == null) {
                sender.sendMessage(color("&c没有这个物品"));
                return true;
            }
            ItemStack built = ItemTag.build(tpl, loreFormat);
            sender.sendMessage(color("&e==== " + tpl.id + " 生成的 Lore ===="));
            if (built.getItemMeta() != null && built.getItemMeta().hasLore()) {
                for (String line : built.getItemMeta().getLore()) {
                    sender.sendMessage(line);
                }
            }
            return true;
        }
        if (sub.equals("repair")) {
            return repair(sender, args);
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
                out.addAll(java.util.Arrays.asList("list", "give", "repair", "reload"));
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
        if (args.length == 2 && args[0].equalsIgnoreCase("repair")) {
            out.addAll(java.util.Arrays.asList("1", "5", "10", "15", "20"));
            return filter(out, args[1]);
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
