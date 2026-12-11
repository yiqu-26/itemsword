# ItemSword - Minecraft 1.8.9 自定义武器/物品插件

配合 Refine（淬炼）插件使用：自定义物品的**基础攻击力**与淬炼出来的攻击力**叠加**。

- 服务端：PaperSpigot / Spigot 1.8.8（1.8.9 客户端）
- Java 8
- 指令：`/isw`（别名 `/itemsword`）

## 功能

- 任意材质都能做成自定义物品（剑、弓、护甲、工具……）
- `attack-damage`：基础攻击力，和 Refine 淬炼出的攻击力叠加
- `attributes`：额外属性，支持 `attack-damage / crit-chance / crit-damage / max-health / armor / defense / movement-speed`
- `lifesteal`：按概率吸血，触发时瞬间回复指定生命
- `effects`：**只有手持/穿戴时才生效**的药水效果，支持全部药水类型，**等级可以超出原版**；
  切换掉该物品后效果立即消失（每 5 tick 同步一次，换手持瞬间触发）
- `enchants`：任意附魔，**等级可以超过原版上限**（例如锋利 12）
- `unbreakable: true`：无法破坏
- `bound-enabled: true`（或 `bound: true`）：绑定物品，死亡不掉落（复活后自动归还）——
  和命数开关**完全独立**，`lives-enabled: false` 时照样生效
- `lives-enabled`：是否开启命数系统（true/false，false 时 lives 配置不生效、Lore 不显示命数）
- `lives` / `max-lives`：命数，每次死亡 -1，归零销毁；可用 `/isw repair <数量>` 修复
- 生命显示：真实血条固定两排 20 颗心（原版 maxHealth=40）；装备提供的额外生命进入独立的**虚拟血量池**，
  受到伤害先扣虚拟池、扣完才扣真实血量，所以血条永远是两排、回血也不会闪红
- 虚拟血量在吃饱且真实血量满时每秒恢复 1 点，直到上限；数值显示在 Refine 的 `❤ 当前 / 上限` 里

## 指令

| 指令 | 说明 |
| --- | --- |
| `/isw help` | 帮助（所有人可用） |
| `/isw list` | 列出所有自定义物品 |
| `/isw give <玩家> <id> [数量]` | 给予自定义物品 |
| `/isw repair <数量>` | 修复手持物品命数（不超过上限） |
| `/isw debug <id>` | 打印生成的 Lore（调试） |
| `/isw reload` | 重载 items.yml |

权限：OP 或 `itemsword.admin`。

## 配置示例（items.yml）

```yaml
items:
  flame_sword:
    material: DIAMOND_SWORD
    name: "&c&l烈焰之剑"
    lore:
      - "&7燃烧吧，凡人之躯。"
    attack-damage: 50          # 基础攻击力（与淬炼叠加）
    attributes:
      crit-chance: 10
      crit-damage: 50
    lifesteal:
      chance: 0.2              # 20% 概率
      heal: 4                  # 回复 4 点生命
    effects:
      - "SPEED:2"              # 等级 2 = III 级（0 = I 级）
      - "FIRE_RESISTANCE:1"
    lives-enabled: true        # 是否开启命数
    lives: 20                  # 初始命数
    max-lives: 20              # 命数上限
    bound-enabled: true        # 死亡不掉落（独立开关）
    unbreakable: true          # 无法破坏
    enchants:
      DAMAGE_ALL: 12           # 锋利 12（超过原版上限）
      FIRE_ASPECT: 5
      DURABILITY: 5
```

- 药水类型用 Bukkit 的 `PotionEffectType` 名称（SPEED / REGENERATION / RESISTANCE / JUMP ...）
- 附魔用 Bukkit 的 `Enchantment` 名称（DAMAGE_ALL 锋利、PROTECTION_ENVIRONMENTAL 保护、DURABILITY 耐久 ...）
- 效果等级是 0 基：`0` = I 级，`2` = III 级，可以继续往上加

## 实现说明

- 物品数据写在 Lore 末尾的黑色隐藏行里（`§0#isw-...`），改配置后需要重新 `/isw give`
- 攻击/暴击/吸血在 `EntityDamageByEntityEvent` 结算；护甲/防御在 `EntityDamageEvent` 结算
- 死亡时遍历掉落物：命数 -1；`bound` 的物品收起来，复活时自动放回背包
- 药水效果每 5 tick 同步一次（持续 60 tick 挂着），只保留当前手持/穿戴物品提供的那几种；
  切换装备时立即移除本插件挂的旧效果（玩家自己喝的同类药水不会被误删）
- 生命上限/移速每秒刷新，并会读取 Refine 插件当前装备的淬炼属性一起计算
