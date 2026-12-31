package pl.goniacz;

import net.citizensnpcs.api.CitizensAPI;
import net.citizensnpcs.api.event.NPCDeathEvent;
import net.citizensnpcs.api.npc.NPC;
import net.citizensnpcs.api.npc.NPCRegistry;
import net.citizensnpcs.api.trait.trait.Equipment;
import net.citizensnpcs.api.trait.trait.Equipment.EquipmentSlot;
import net.citizensnpcs.trait.SkinTrait;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.*;

public class Goniacz extends JavaPlugin implements Listener {
    private static final int MAX_BOTS = 10;

    private final List<Bot> bots = new ArrayList<>();
    private final Set<Block> webs = new HashSet<>();
    private final Set<Block> boxBlocks = new HashSet<>();
    private NPCRegistry registry;
    private boolean active;
    private String targetName; // null = najblizszy gracz

    private static class Bot {
        NPC npc;
        int tick, apples = 8, eating, attackWait, jumping, pearlWait = 60, webWait = 60;
        int totemTimer, armorTimer, pillar, mineTicks, mineNeeded;
        Block mining, pillarBlock;
        Location lastPos;
        boolean stuck;
        int appleWait, flee, fleeWait, potion, potionWait, nemosWait = 100;
        final Deque<Block> nemos = new ArrayDeque<>();
        int nemosLeft;
        Block nemosCell;
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        registry = CitizensAPI.createInMemoryNPCRegistry("goniacz");
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, () -> new ArrayList<>(bots).forEach(this::tick), 1L, 1L);
    }

    @Override
    public void onDisable() {
        removeAll();
        webs.forEach(this::removeWeb);
        boxBlocks.forEach(this::removeBox);
    }

    // ---------- komendy ----------

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length > 0 ? args[0].toLowerCase() : "";
        switch (sub) {
            case "spawn" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("Spawn tylko dla gracza.");
                    return true;
                }
                int count = 1;
                if (args.length > 1) {
                    try {
                        count = Integer.parseInt(args[1]);
                    } catch (NumberFormatException e) {
                        sender.sendMessage("Uzyj: /goniacz spawn 3");
                        return true;
                    }
                }
                for (int i = 0; i < count && bots.size() < MAX_BOTS; i++) spawn(player, i);
                sender.sendMessage("Botow na swiecie: " + bots.size());
            }
            case "on" -> {
                active = true;
                sender.sendMessage("SecretKiller poluje!");
            }
            case "stop" -> {
                active = false;
                for (Bot b : bots) {
                    b.npc.getNavigator().cancelNavigation();
                    b.mining = null;
                    b.pillar = 0;
                    b.flee = 0;
                    b.nemos.clear();
                    b.nemosLeft = 0;
                }
                sender.sendMessage("SecretKiller stoi.");
            }
            case "target" -> {
                if (args.length < 2 || args[1].equalsIgnoreCase("off")) {
                    targetName = null;
                    sender.sendMessage("Cel: najblizszy gracz.");
                } else if (Bukkit.getPlayerExact(args[1]) == null) {
                    sender.sendMessage("Nie ma takiego gracza.");
                } else {
                    targetName = args[1];
                    sender.sendMessage("Cel: " + targetName);
                }
            }
            case "remove" -> {
                removeAll();
                sender.sendMessage("Usunieto boty.");
            }
            default -> sender.sendMessage("/goniacz spawn [ile] | on | stop | target <nick/off> | remove");
        }
        return true;
    }

    // ---------- tworzenie ----------

    private void spawn(Player player, int number) {
        Bot b = new Bot();
        b.npc = registry.createNPC(EntityType.PLAYER, "SecretKiller");
        b.npc.setProtected(false);
        String value = getConfig().getString("skin-value", "");
        String signature = getConfig().getString("skin-signature", "");
        if (!value.isEmpty() && !signature.isEmpty()) {
            b.npc.getOrAddTrait(SkinTrait.class).setSkinPersistent("SecretKiller", signature, value);
        }
        b.npc.spawn(player.getLocation().add(2 + number % 5, 0, number / 5));
        for (EquipmentSlot slot : List.of(EquipmentSlot.HELMET, EquipmentSlot.CHESTPLATE,
                EquipmentSlot.LEGGINGS, EquipmentSlot.BOOTS)) {
            equip(b, slot, armor(slot));
        }
        equip(b, EquipmentSlot.HAND, sword());
        equip(b, EquipmentSlot.OFF_HAND, new ItemStack(Material.TOTEM_OF_UNDYING));
        if (b.npc.getEntity() instanceof LivingEntity body) {
            double health = getConfig().getDouble("health", 20);
            body.getAttribute(Attribute.MAX_HEALTH).setBaseValue(health);
            body.setHealth(health);
        }
        b.npc.getNavigator().getDefaultParameters().speedModifier(1.6f).range(100);
        bots.add(b);
    }

    private void equip(Bot b, EquipmentSlot slot, ItemStack item) {
        b.npc.getOrAddTrait(Equipment.class).set(slot, item);
    }

    private ItemStack armor(EquipmentSlot slot) {
        Material type = switch (slot) {
            case HELMET -> Material.NETHERITE_HELMET;
            case CHESTPLATE -> Material.NETHERITE_CHESTPLATE;
            case LEGGINGS -> Material.NETHERITE_LEGGINGS;
            default -> Material.NETHERITE_BOOTS;
        };
        ItemStack item = new ItemStack(type);
        item.addEnchantment(Enchantment.PROTECTION, 4);
        item.addEnchantment(Enchantment.UNBREAKING, 3);
        return item;
    }

    private ItemStack sword() {
        ItemStack item = new ItemStack(Material.NETHERITE_SWORD);
        item.addEnchantment(Enchantment.SHARPNESS, 5);
        return item;
    }

    private ItemStack pickaxe() {
        ItemStack item = new ItemStack(Material.NETHERITE_PICKAXE);
        item.addEnchantment(Enchantment.EFFICIENCY, 5);
        item.addEnchantment(Enchantment.UNBREAKING, 3);
        return item;
    }

    // ---------- glowna petla ----------

    private void tick(Bot b) {
        if (!b.npc.isSpawned() || !(b.npc.getEntity() instanceof LivingEntity body)) return;
        b.tick++;
        if (b.attackWait > 0) b.attackWait--;
        if (b.pearlWait > 0) b.pearlWait--;
        if (b.webWait > 0) b.webWait--;
        refill(b, body);

        if (b.appleWait > 0) b.appleWait--;
        if (b.potionWait > 0) b.potionWait--;
        if (b.fleeWait > 0) b.fleeWait--;
        if (b.nemosWait > 0) b.nemosWait--;

        if (b.eating > 0) {
            if (--b.eating == 0) {
                body.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 100, 1));
                body.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 2400, 0));
                equip(b, EquipmentSlot.HAND, sword());
            }
            if (b.flee == 0) return;
        } else if (b.potion > 0) {
            if (--b.potion == 0) drink(b, body);
            if (b.flee == 0) return;
        } else if (b.apples > 0 && b.appleWait == 0 && body.getHealth() <= maxHealth(body) / 2) {
            b.apples--;
            b.eating = 32;
            b.appleWait = 200;
            b.mining = null;
            if (b.flee == 0) b.npc.getNavigator().cancelNavigation();
            equip(b, EquipmentSlot.HAND, new ItemStack(Material.GOLDEN_APPLE));
            return;
        }
        if (!active) return;

        Player target = findTarget(body);
        if (target == null) {
            b.npc.getNavigator().cancelNavigation();
            return;
        }
        // ucieczka: malo zycia albo stracony totem
        EntityEquipment worn = body.getEquipment();
        boolean noTotem = worn != null && empty(worn.getItemInOffHand());
        double life = body.getHealth() / maxHealth(body);
        if (b.flee == 0 && b.fleeWait == 0 && b.nemosLeft == 0 && (noTotem || life < 0.35)) {
            b.flee = 160;
            b.mining = null;
            b.pillar = 0;
            b.jumping = 0;
            if (b.eating == 0 && b.potion == 0) equip(b, EquipmentSlot.HAND, sword());
        }
        if (b.flee > 0) {
            b.flee--;
            if (b.flee == 0 || (!noTotem && life > 0.6)) {
                b.flee = 0;
                b.fleeWait = 200;
            } else {
                runAway(b, body, target);
                return;
            }
        }
        // potki: sila II, speed II, regeneracja II
        if (b.potionWait == 0 && b.eating == 0 && b.mining == null
                && !body.hasPotionEffect(PotionEffectType.STRENGTH)) {
            startPotion(b);
            return;
        }
        if (b.nemosLeft > 0) {
            nemosTick(b, body, target);
            return;
        }
        if (b.mining != null) {
            mine(b, body);
            return;
        }
        if (b.pillar > 0) {
            if (--b.pillar == 0 && b.pillarBlock.isReplaceable()) {
                b.pillarBlock.setType(Material.COBBLESTONE);
            }
            return;
        }

        Location here = body.getLocation();
        Location there = target.getLocation();
        double dist = here.distance(there);
        double flat = Math.hypot(there.getX() - here.getX(), there.getZ() - here.getZ());

        if (b.tick % 20 == 0) {
            b.stuck = b.lastPos != null && b.lastPos.getWorld() == here.getWorld()
                    && b.lastPos.distance(here) < 0.5 && dist > 3.5;
            b.lastPos = here.clone();
        }

        // rzut perla, gdy cel ucieknie
        if (dist > 12 && b.pearlWait == 0 && body.hasLineOfSight(target)) {
            throwPearl(body, target);
            b.pearlWait = 120;
        }

        // budowanie w gore
        if (grounded(target) && there.getY() - here.getY() >= 2 && flat < 4 && body.isOnGround()) {
            b.npc.getNavigator().cancelNavigation();
            b.pillarBlock = here.getBlock();
            body.setVelocity(new Vector(0, 0.45, 0));
            b.pillar = 7;
            return;
        }

        // przekopywanie sie
        if (getConfig().getBoolean("destroy-blocks", true)
                && (b.stuck || (dist < 6 && !body.hasLineOfSight(target)))) {
            Block wall = findWall(body, target);
            if (wall != null) {
                startMining(b, wall);
                return;
            }
        }

        // most nad dziura
        if (b.stuck && body.isOnGround() && grounded(target)) {
            bridge(body, target);
        }

        // nemos: box z obsydianu i pajeczyna na glowe
        if (b.nemosWait == 0 && b.jumping == 0 && body.isOnGround() && grounded(target) && underground(target)
                && nextTo(here.getBlock(), there.getBlock())) {
            startNemos(b, body, target);
            return;
        }

        // pajeczyna pod nogi celu, tylko gdy stoi na ziemi
        if (dist < 5 && b.webWait == 0 && grounded(target) && there.getBlock().getType().isAir()) {
            Block web = there.getBlock();
            web.setType(Material.COBWEB);
            webs.add(web);
            getServer().getScheduler().runTaskLater(this, () -> removeWeb(web), 80L);
            b.webWait = 160;
        }

        // poscig
        if (b.tick % 5 == 0) {
            var current = b.npc.getNavigator().getEntityTarget();
            if (current == null || !current.getTarget().equals(target)) {
                b.npc.getNavigator().setTarget(target, false);
                // w biegu tez patrzy na cel
                b.npc.getNavigator().getLocalParameters().lookAtFunction(nav -> target.getEyeLocation());
            }
            if (body instanceof Player p) p.setSprinting(true);
        }
        // doskok
        if (dist > 3.5 && dist < 8 && b.tick % 30 == 0 && body.isOnGround() && body.hasLineOfSight(target)) {
            Vector leap = there.toVector().subtract(here.toVector()).setY(0).normalize().multiply(0.6);
            body.setVelocity(leap.setY(0.38));
        }

        attack(b, body, target, dist);
    }

    private Player findTarget(LivingEntity body) {
        if (targetName != null) {
            Player p = Bukkit.getPlayerExact(targetName);
            return p != null && canHunt(p, body) ? p : null;
        }
        Player nearest = null;
        double best = Double.MAX_VALUE;
        for (Player p : body.getWorld().getPlayers()) {
            if (!canHunt(p, body)) continue;
            double d = p.getLocation().distanceSquared(body.getLocation());
            if (d < best) {
                best = d;
                nearest = p;
            }
        }
        return nearest;
    }

    private boolean canHunt(Player p, LivingEntity body) {
        return !p.hasMetadata("NPC") && !p.isDead() && p.getWorld() == body.getWorld()
                && (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE);
    }

    // skok, a po chwili krytyk w locie w dol
    private void attack(Bot b, LivingEntity body, Player target, double dist) {
        // patrzy na cel (takze w gore i w dol) zanim uderzy
        if (dist < 10) b.npc.faceLocation(target.getEyeLocation());
        if (b.jumping > 0) {
            if (--b.jumping == 0 && dist < 3.6 && body.hasLineOfSight(target)) {
                body.swingMainHand();
                var strength = body.getPotionEffect(PotionEffectType.STRENGTH);
                double base = 8 + (strength == null ? 0 : 3 * (strength.getAmplifier() + 1));
                target.damage(base * 1.5 + 3, body);
                target.getWorld().spawnParticle(Particle.CRIT, target.getLocation().add(0, 1, 0), 20);
                target.getWorld().playSound(target.getLocation(), Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, 1f);
            }
            return;
        }
        if (dist < 3.2 && b.attackWait == 0 && body.isOnGround()) {
            body.setVelocity(body.getVelocity().setY(0.42));
            b.jumping = 7;
            b.attackWait = 13;
        }
    }

    private void refill(Bot b, LivingEntity body) {
        EntityEquipment worn = body.getEquipment();
        if (worn == null) return;
        // nowy totem po 4,5 sekundy
        if (!empty(worn.getItemInOffHand())) {
            b.totemTimer = 0;
        } else if (++b.totemTimer >= 90) {
            equip(b, EquipmentSlot.OFF_HAND, new ItemStack(Material.TOTEM_OF_UNDYING));
            b.totemTimer = 0;
        }
        boolean missing = empty(worn.getHelmet()) || empty(worn.getChestplate())
                || empty(worn.getLeggings()) || empty(worn.getBoots());
        // nowa czesc zbroi po 3 sekundach
        if (!missing) b.armorTimer = 0;
        if (missing && ++b.armorTimer >= 60) {
            if (empty(worn.getHelmet())) equip(b, EquipmentSlot.HELMET, armor(EquipmentSlot.HELMET));
            if (empty(worn.getChestplate())) equip(b, EquipmentSlot.CHESTPLATE, armor(EquipmentSlot.CHESTPLATE));
            if (empty(worn.getLeggings())) equip(b, EquipmentSlot.LEGGINGS, armor(EquipmentSlot.LEGGINGS));
            if (empty(worn.getBoots())) equip(b, EquipmentSlot.BOOTS, armor(EquipmentSlot.BOOTS));
            b.armorTimer = 0;
        }
    }

    private boolean empty(ItemStack item) {
        return item == null || item.getType().isAir();
    }

    // ---------- ucieczka, potki, nemos ----------

    private double maxHealth(LivingEntity body) {
        return body.getAttribute(Attribute.MAX_HEALTH).getValue();
    }

    private boolean grounded(Player p) {
        return !p.isGliding() && !p.isFlying()
                && !p.getLocation().subtract(0, 0.2, 0).getBlock().isPassable();
    }

    // pod ziemia = prawie nie dochodzi swiatlo z nieba
    private boolean underground(Player p) {
        return p.getEyeLocation().getBlock().getLightFromSky() <= 4;
    }

    private void runAway(Bot b, LivingEntity body, Player target) {
        Vector away = body.getLocation().toVector().subtract(target.getLocation().toVector()).setY(0);
        if (away.lengthSquared() < 0.01) away = new Vector(1, 0, 0);
        away.normalize();
        if (b.tick % 10 == 0) {
            b.npc.getNavigator().setTarget(body.getLocation().add(away.clone().multiply(12)));
        }
        if (b.tick % 15 == 0 && body.isOnGround()) {
            body.setVelocity(away.clone().multiply(0.6).setY(0.38));
        }
        if (b.pearlWait == 0 && body.getLocation().distance(target.getLocation()) < 8) {
            body.launchProjectile(EnderPearl.class, away.clone().multiply(1.2).setY(0.3));
            b.pearlWait = 200;
        }
    }

    private void startPotion(Bot b) {
        b.potion = 15;
        b.potionWait = 600;
        equip(b, EquipmentSlot.HAND, new ItemStack(Material.SPLASH_POTION));
    }

    private void drink(Bot b, LivingEntity body) {
        body.swingMainHand();
        body.getWorld().playSound(body.getLocation(), Sound.ENTITY_SPLASH_POTION_BREAK, 1f, 1f);
        body.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 1800, 1));
        body.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 1800, 1));
        body.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 440, 1));
        equip(b, EquipmentSlot.HAND, sword());
    }

    private boolean nextTo(Block a, Block b) {
        return a.getY() == b.getY() && Math.abs(a.getX() - b.getX()) + Math.abs(a.getZ() - b.getZ()) == 1;
    }

    // nemos: oboje w ciasnym boxie 2x1, cel w pajeczynie, bot z dzwignia bije w srodku
    private void startNemos(Bot b, LivingEntity body, Player target) {
        b.nemosWait = 900;
        b.nemosLeft = 400;
        b.npc.getNavigator().cancelNavigation();
        Block his = target.getLocation().getBlock();
        Block mine = body.getLocation().getBlock();
        b.nemosCell = his;
        b.nemos.clear();
        // najpierw dach
        b.nemos.add(his.getRelative(0, 2, 0));
        b.nemos.add(mine.getRelative(0, 2, 0));
        // potem sciany
        int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int y = 0; y <= 1; y++) {
            for (Block cell : List.of(his, mine)) {
                for (int[] side : sides) {
                    Block wall = cell.getRelative(side[0], 0, side[1]);
                    if (!wall.equals(his) && !wall.equals(mine)) b.nemos.add(wall.getRelative(0, y, 0));
                }
            }
        }
        placeWeb(his.getRelative(0, 1, 0));
        // dzwignia pod botem, zeby nie dostal pajeczyny w nogi
        if (mine.getType().isAir() && mine.getRelative(0, -1, 0).getType().isSolid()) {
            var lever = Material.LEVER.createBlockData();
            ((org.bukkit.block.data.FaceAttachable) lever)
                    .setAttachedFace(org.bukkit.block.data.FaceAttachable.AttachedFace.FLOOR);
            mine.setBlockData(lever);
            boxBlocks.add(mine);
            getServer().getScheduler().runTaskLater(this, () -> removeBox(mine), 600L);
        }
    }

    private void nemosTick(Bot b, LivingEntity body, Player target) {
        b.nemosLeft--;
        double dist = body.getLocation().distance(target.getLocation());
        if (dist > 3 || target.getLocation().getBlock().getY() > b.nemosCell.getY() + 1) {
            b.nemosLeft = 0; // cel uciekl z boxa
        }
        if (b.nemosLeft == 0) {
            b.nemos.clear();
            equip(b, EquipmentSlot.HAND, sword());
            return;
        }
        b.npc.faceLocation(target.getEyeLocation());
        if (!b.nemos.isEmpty() && b.tick % 2 == 0) {
            Block next = b.nemos.poll();
            boolean occupied = !next.getWorld().getNearbyEntities(
                    org.bukkit.util.BoundingBox.of(next), e -> e instanceof LivingEntity).isEmpty();
            if (next.isReplaceable() && !occupied) {
                equip(b, EquipmentSlot.HAND, new ItemStack(Material.OBSIDIAN));
                body.swingMainHand();
                next.setType(Material.OBSIDIAN);
                boxBlocks.add(next);
                getServer().getScheduler().runTaskLater(this, () -> removeBox(next), 600L);
            }
            if (b.nemos.isEmpty()) equip(b, EquipmentSlot.HAND, sword());
        }
        // poprawia pajeczyne, gdy cel ja zniszczy
        if (b.webWait == 0 && grounded(target)) {
            placeWeb(target.getLocation().getBlock().getRelative(0, 1, 0));
            b.webWait = 60;
        }
        attack(b, body, target, dist);
    }

    private void placeWeb(Block web) {
        if (!web.getType().isAir()) return;
        web.setType(Material.COBWEB);
        webs.add(web);
        getServer().getScheduler().runTaskLater(this, () -> removeWeb(web), 80L);
    }

    private void removeBox(Block block) {
        if (boxBlocks.contains(block)
                && (block.getType() == Material.OBSIDIAN || block.getType() == Material.LEVER)) {
            block.setType(Material.AIR);
        }
    }

    // ---------- bloki i perly ----------

    private Block findWall(LivingEntity body, Player target) {
        Vector dir = target.getLocation().toVector().subtract(body.getLocation().toVector()).setY(0);
        if (dir.lengthSquared() > 0.01) {
            dir.normalize();
            for (double step : new double[]{0.7, 1.3}) {
                for (int y = 1; y >= 0; y--) {
                    Block block = body.getLocation().add(dir.getX() * step, y, dir.getZ() * step).getBlock();
                    if (breakable(block)) return block;
                }
            }
        }
        Vector toEyes = target.getEyeLocation().toVector().subtract(body.getEyeLocation().toVector());
        if (toEyes.lengthSquared() < 0.01) return null;
        var hit = body.getWorld().rayTraceBlocks(body.getEyeLocation(), toEyes.normalize(), 4.5);
        if (hit != null && hit.getHitBlock() != null && breakable(hit.getHitBlock())) return hit.getHitBlock();
        return null;
    }

    private boolean breakable(Block block) {
        return !block.isPassable() && block.getType().getHardness() >= 0;
    }

    private void startMining(Bot b, Block block) {
        b.mining = block;
        b.mineTicks = 0;
        b.mineNeeded = Math.max(3, (int) Math.ceil(block.getType().getHardness() * 30 / 35));
        b.npc.getNavigator().cancelNavigation();
        equip(b, EquipmentSlot.HAND, pickaxe());
    }

    private void mine(Bot b, LivingEntity body) {
        Block block = b.mining;
        boolean gone = block.getWorld() != body.getWorld() || !breakable(block)
                || block.getLocation().add(0.5, 0.5, 0.5).distance(body.getEyeLocation()) > 6;
        if (!gone) {
            body.swingMainHand();
            float progress = Math.min(1f, (float) ++b.mineTicks / b.mineNeeded);
            for (Player p : block.getWorld().getPlayers()) {
                p.sendBlockDamage(block.getLocation(), progress, body.getEntityId());
            }
            if (b.mineTicks < b.mineNeeded) return;
            block.breakNaturally(pickaxe());
        }
        b.mining = null;
        b.stuck = false;
        equip(b, EquipmentSlot.HAND, sword());
    }

    private void bridge(LivingEntity body, Player target) {
        Vector dir = target.getLocation().toVector().subtract(body.getLocation().toVector()).setY(0);
        if (dir.lengthSquared() < 1) return;
        dir.normalize();
        Block under = body.getLocation().add(dir.getX(), -1, dir.getZ()).getBlock();
        if (under.isReplaceable()) under.setType(Material.COBBLESTONE);
    }

    private void throwPearl(LivingEntity body, Player target) {
        Vector diff = target.getLocation().toVector().subtract(body.getEyeLocation().toVector());
        double time = Math.max(1, diff.length() / 1.8);
        Vector velocity = diff.multiply(1 / time).add(new Vector(0, 0.015 * time, 0));
        body.launchProjectile(EnderPearl.class, velocity);
    }

    private void removeWeb(Block web) {
        if (web.getType() == Material.COBWEB) web.setType(Material.AIR);
    }

    // ---------- zdarzenia ----------

    @EventHandler
    public void onPearl(ProjectileHitEvent event) {
        if (!(event.getEntity() instanceof EnderPearl pearl)) return;
        for (Bot b : bots) {
            if (b.npc.isSpawned() && b.npc.getEntity().equals(pearl.getShooter())) {
                Location to = pearl.getLocation();
                to.setDirection(b.npc.getEntity().getLocation().getDirection());
                event.setCancelled(true);
                pearl.remove();
                b.npc.teleport(to, PlayerTeleportEvent.TeleportCause.PLUGIN);
                return;
            }
        }
    }

    @EventHandler
    public void onDeath(NPCDeathEvent event) {
        for (Bot b : bots) {
            if (event.getNPC() != b.npc) continue;
            event.getDrops().clear();
            getServer().getScheduler().runTask(this, () -> {
                bots.remove(b);
                b.npc.destroy();
            });
            return;
        }
    }

    private void removeAll() {
        bots.forEach(b -> b.npc.destroy());
        bots.clear();
        active = false;
    }
}
