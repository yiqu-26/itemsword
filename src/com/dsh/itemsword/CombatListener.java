package com.dsh.itemsword;

import org.bukkit.Effect;
import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.inventory.ItemStack;

import java.util.Map;
import java.util.Random;

/**
 * 自定义物品的战斗结算：基础攻击力、暴击、吸血、护甲/防御减伤
 */
public class CombatListener implements Listener {

    private final ItemSwordPlugin plugin;
    private final Random random = new Random();

    public CombatListener(ItemSwordPlugin plugin) {
        this.plugin = plugin;
    }

    private Player resolveAttacker(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player) {
            return (Player) event.getDamager();
        }
        if (event.getDamager() instanceof org.bukkit.entity.Projectile) {
            org.bukkit.entity.Projectile proj = (org.bukkit.entity.Projectile) event.getDamager();
            if (proj.getShooter() instanceof Player) {
                return (Player) proj.getShooter();
            }
        }
        return null;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onAttack(EntityDamageByEntityEvent event) {
        Player attacker = resolveAttacker(event);
        if (attacker == null) {
            return;
        }
        ItemTag.Data data = ItemTag.parse(attacker.getItemInHand());
        if (data == null) {
            return;
        }
        double damage = event.getDamage();
        damage += data.attack;
        Integer atk = data.attrs.get("attack-damage");
        if (atk != null) {
            damage += atk;
        }
        Integer critChance = data.attrs.get("crit-chance");
        if (critChance != null && critChance > 0 && random.nextInt(100) < critChance) {
            double critDamage = data.attrs.containsKey("crit-damage") ? data.attrs.get("crit-damage") : 0;
            damage *= 1.0 + critDamage / 100.0;
            Location loc = event.getEntity().getLocation().add(0, 1, 0);
            loc.getWorld().playEffect(loc, Effect.CRIT, 0);
        }
        event.setDamage(damage);

        if (data.lifeChance > 0 && data.lifeHeal > 0 && random.nextDouble() < data.lifeChance) {
            double max = attacker.getMaxHealth();
            double heal = Math.min(max, attacker.getHealth() + data.lifeHeal);
            if (heal > attacker.getHealth()) {
                attacker.setHealth(heal);
                attacker.getWorld().playEffect(attacker.getLocation().add(0, 1, 0), Effect.HEART, 0);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamaged(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player)) {
            return;
        }
        Player victim = (Player) event.getEntity();
        int armor = 0;
        int defense = 0;
        for (ItemStack item : allGear(victim)) {
            ItemTag.Data d = ItemTag.parse(item);
            if (d == null) {
                continue;
            }
            Integer a = d.attrs.get("armor");
            Integer df = d.attrs.get("defense");
            if (a != null) {
                armor += a;
            }
            if (df != null) {
                defense += df;
            }
        }
        double reduction = Math.min(0.8, armor * 0.04 + defense / 100.0);
        if (reduction > 0) {
            event.setDamage(event.getDamage() * (1.0 - reduction));
        }
    }

    private java.util.List<ItemStack> allGear(Player player) {
        java.util.List<ItemStack> list = new java.util.ArrayList<ItemStack>();
        list.add(player.getItemInHand());
        for (ItemStack armor : player.getInventory().getArmorContents()) {
            list.add(armor);
        }
        return list;
    }
}
