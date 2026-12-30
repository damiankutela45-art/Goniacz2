package pl.goniacz;

import net.citizensnpcs.api.CitizensAPI;
import net.citizensnpcs.api.event.NPCDeathEvent;
import net.citizensnpcs.trait.SkinTrait;
import net.citizensnpcs.api.npc.NPC;
import net.citizensnpcs.api.npc.NPCRegistry;
import net.citizensnpcs.api.trait.trait.Equipment;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

public class Goniacz extends JavaPlugin implements Listener {
    private static final int APPLES = 8;

    private NPCRegistry registry;
    private NPC npc;
    private boolean active;
    private boolean eating;
    private int apples;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        registry = CitizensAPI.createInMemoryNPCRegistry("goniacz");
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, this::tick, 10L, 10L);
    }

    @Override
    public void onDisable() {
        remove();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length > 0 ? args[0].toLowerCase() : "";
        switch (sub) {
            case "spawn" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("Spawn tylko dla gracza.");
                    return true;
                }
                spawn(player);
                sender.sendMessage("SecretKiller stoi obok. Wpisz /goniacz on");
            }
            case "on", "stop" -> {
                if (npc == null || !npc.isSpawned()) {
                    sender.sendMessage("Najpierw /goniacz spawn");
                    return true;
                }
                active = sub.equals("on");
                if (!active) npc.getNavigator().cancelNavigation();
                sender.sendMessage(active ? "SecretKiller poluje!" : "SecretKiller stoi.");
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    private void spawn(Player player) {
        remove();
        npc = registry.createNPC(EntityType.PLAYER, "SecretKiller");
        npc.setProtected(false); // mozna go zabic

        String value = getConfig().getString("skin-value", "");
        String signature = getConfig().getString("skin-signature", "");
        if (!value.isEmpty() && !signature.isEmpty()) {
            npc.getOrAddTrait(SkinTrait.class).setSkinPersistent("SecretKiller", signature, value);
        }

        npc.spawn(player.getLocation().add(2, 0, 0));

        Equipment eq = npc.getOrAddTrait(Equipment.class);
        eq.set(Equipment.EquipmentSlot.HELMET, armor(Material.NETHERITE_HELMET));
        eq.set(Equipment.EquipmentSlot.CHESTPLATE, armor(Material.NETHERITE_CHESTPLATE));
        eq.set(Equipment.EquipmentSlot.LEGGINGS, armor(Material.NETHERITE_LEGGINGS));
        eq.set(Equipment.EquipmentSlot.BOOTS, armor(Material.NETHERITE_BOOTS));
        eq.set(Equipment.EquipmentSlot.HAND, sword());

        npc.getNavigator().getDefaultParameters().speedModifier(1.2f).range(100);
        apples = APPLES;
        eating = false;
        active = false;
    }

    private ItemStack armor(Material type) {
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

    private void tick() {
        if (npc == null || !npc.isSpawned() || eating) return;
        if (apples > 0 && npc.getEntity() instanceof LivingEntity body && body.getHealth() <= 10) {
            eatApple();
            return;
        }
        if (active) chase();
    }

    private void eatApple() {
        eating = true;
        apples--;
        NPC eater = npc;
        npc.getNavigator().cancelNavigation();
        npc.getOrAddTrait(Equipment.class)
           .set(Equipment.EquipmentSlot.HAND, new ItemStack(Material.GOLDEN_APPLE));
        // jedzenie trwa 32 ticki, tak jak u gracza
        getServer().getScheduler().runTaskLater(this, () -> {
            if (npc != eater || !eater.isSpawned()) return;
            LivingEntity body = (LivingEntity) eater.getEntity();
            body.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 100, 1));
            body.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 2400, 0));
            eater.getOrAddTrait(Equipment.class).set(Equipment.EquipmentSlot.HAND, sword());
            eating = false;
        }, 32L);
    }

    @EventHandler
    public void onDeath(NPCDeathEvent event) {
        if (event.getNPC() != npc) return;
        event.getDrops().clear(); // zeby nie farmic netherite
        getServer().getScheduler().runTask(this, this::remove);
    }

    private void chase() {
        var here = npc.getEntity().getLocation();
        Player nearest = null;
        double best = Double.MAX_VALUE;
        for (Player p : here.getWorld().getPlayers()) {
            if (p.hasMetadata("NPC") || p.isDead()) continue;
            if (p.getGameMode() != GameMode.SURVIVAL && p.getGameMode() != GameMode.ADVENTURE) continue;
            double d = p.getLocation().distanceSquared(here);
            if (d < best) {
                best = d;
                nearest = p;
            }
        }
        if (nearest == null) {
            npc.getNavigator().cancelNavigation();
            return;
        }
        var target = npc.getNavigator().getEntityTarget();
        if (target == null || !target.getTarget().equals(nearest)) {
            npc.getNavigator().setTarget(nearest, true); // true = atakuj
        }
    }

    private void remove() {
        if (npc != null) {
            npc.destroy();
            npc = null;
        }
        active = false;
        eating = false;
    }
}
