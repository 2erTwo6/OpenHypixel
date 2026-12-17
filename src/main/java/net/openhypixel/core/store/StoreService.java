package net.openhypixel.core.store;

import net.openhypixel.api.OpenHypixel;
import net.openhypixel.api.core.ProfileService;
import net.openhypixel.api.core.Rank;
import net.openhypixel.core.CoreConfig;
import net.openhypixel.core.HypixelFormat;
import net.openhypixel.core.profile.ProfileData;
import net.openhypixel.core.profile.ProfileServiceImpl;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * STORE.HYPIXEL.NET-style store: fully configurable product list (config.yml "store.products"), real vs infinite
 * shopping mode. Real mode charges the player's coins; infinite mode makes every purchase free and unlimited.
 */
public final class StoreService {
    public static final class Product {
        public String id = "item";
        public String name = "&aItem";
        public String material = "EMERALD";
        public int data = 0;
        public int amount = 1;
        public int slot = 10;
        public double price = 0;
        /** Currency: bw (Bed Wars coins), sw (SkyWars coins), none (free). */
        public String currency = "bw";
        public List<String> description = new ArrayList<String>();
        public List<String> commands = new ArrayList<String>();
        /** Optional rank granted on purchase (VIP, VIP_PLUS, MVP, MVP_PLUS, MVP_PLUS_PLUS). */
        public String rank = "";
        public boolean enabled = true;
    }

    private final JavaPlugin plugin;
    private final CoreConfig coreConfig;
    private final List<Product> products = new ArrayList<Product>();
    public String title = ChatColor.BOLD + "SERVER STORE";
    public boolean infiniteMode = false;

    public StoreService(JavaPlugin plugin, CoreConfig coreConfig) {
        this.plugin = plugin;
        this.coreConfig = coreConfig;
        load();
    }

    public List<Product> products() { return products; }

    public void load() {
        products.clear();
        ConfigurationSection s = plugin.getConfig().getConfigurationSection("store");
        if (s != null) {
            title = CoreConfig.color(s.getString("title", "&e&lSERVER STORE"));
            String mode = s.getString("mode", infiniteMode ? "infinite" : "real");
            infiniteMode = "infinite".equalsIgnoreCase(mode) || "unlimited".equalsIgnoreCase(mode);
            ConfigurationSection ps = s.getConfigurationSection("products");
            if (ps != null) {
                for (String key : ps.getKeys(false)) {
                    ConfigurationSection c = ps.getConfigurationSection(key);
                    if (c == null) continue;
                    Product p = new Product();
                    p.id = key;
                    p.name = CoreConfig.color(c.getString("name", "&a" + key));
                    p.material = c.getString("material", "EMERALD");
                    p.data = c.getInt("data", 0);
                    p.amount = Math.max(1, Math.min(64, c.getInt("amount", 1)));
                    p.slot = Math.max(0, Math.min(53, c.getInt("slot", 10)));
                    p.price = Math.max(0, c.getDouble("price", 0));
                    p.currency = c.getString("currency", "bw").toLowerCase(Locale.ROOT);
                    p.description = new ArrayList<String>(c.getStringList("description"));
                    p.commands = new ArrayList<String>(c.getStringList("commands"));
                    p.rank = c.getString("rank", "");
                    p.enabled = c.getBoolean("enabled", true);
                    if (p.enabled) products.add(p);
                }
            }
        }
        if (products.isEmpty()) defaults();
    }

    private void defaults() {
        title = CoreConfig.color("&e&lSERVER STORE");
        Product vip = new Product();
        vip.id = "vip"; vip.name = "&a&lVIP"; vip.material = "GOLD_INGOT"; vip.slot = 20; vip.price = 50000; vip.currency = "bw";
        vip.description.add("&7Unlock the VIP rank on the network.");
        vip.rank = "VIP";
        products.add(vip);

        Product mvp = new Product();
        mvp.id = "mvp_plus"; mvp.name = "&b&lMVP&c&l+"; mvp.material = "DIAMOND"; mvp.slot = 22; mvp.price = 150000; mvp.currency = "bw";
        mvp.description.add("&7Unlock the MVP+ rank on the network.");
        mvp.rank = "MVP_PLUS";
        products.add(mvp);

        Product bwCoins = new Product();
        bwCoins.id = "bedwars_coins"; bwCoins.name = "&aBed Wars Coins"; bwCoins.material = "EMERALD"; bwCoins.amount = 10; bwCoins.slot = 29;
        bwCoins.price = 5000; bwCoins.currency = "sw";
        bwCoins.description.add("&7Exchange SkyWars coins for Bed Wars coins.");
        bwCoins.commands.add("console:oh givecoins %player% bw 10000");
        products.add(bwCoins);

        Product swCoins = new Product();
        swCoins.id = "skywars_coins"; swCoins.name = "&bSkyWars Coins"; swCoins.material = "DIAMOND"; swCoins.amount = 10; swCoins.slot = 31;
        swCoins.price = 5000; swCoins.currency = "bw";
        swCoins.description.add("&7Exchange Bed Wars coins for SkyWars coins.");
        swCoins.commands.add("console:oh givecoins %player% sw 10000");
        products.add(swCoins);

        Product booster = new Product();
        booster.id = "network_booster"; booster.name = "&d&lNetwork Booster"; booster.material = "NETHER_STAR"; booster.slot = 33;
        booster.price = 25000; booster.currency = "bw";
        booster.description.add("&7Activate a Network Booster for everyone!");
        products.add(booster);

        Product box = new Product();
        box.id = "mystery_box"; box.name = "&6Mystery Box"; box.material = "CHEST"; box.slot = 40;
        box.price = 2500; box.currency = "bw";
        box.description.add("&7A chance at exclusive cosmetics!");
        products.add(box);
    }

    public boolean isInfinite() { return infiniteMode; }

    public void setInfinite(boolean on) {
        infiniteMode = on;
        plugin.getConfig().set("store.mode", on ? "infinite" : "real");
        try { plugin.saveConfig(); } catch (Throwable ignored) {}
    }

    /** @return null on success, otherwise an error message for the player. */
    public String purchase(Player p, Product item) {
        if (item == null) return ChatColor.RED + "Unknown product.";
        ProfileServiceImpl ps = (ProfileServiceImpl) OpenHypixel.find(ProfileService.class);
        ProfileData d = ps == null ? null : ps.data(p);
        if (d == null) return ChatColor.RED + "Profile unavailable.";
        if (!infiniteMode) {
            double price = item.price;
            if (price > 0) {
                if ("bw".equals(item.currency)) {
                    if (d.bwCoins < price) return ChatColor.RED + "Not enough Bed Wars coins! Need " + HypixelFormat.commas((long) price);
                    d.bwCoins -= (long) price;
                } else if ("sw".equals(item.currency)) {
                    if (d.swCoins < price) return ChatColor.RED + "Not enough SkyWars coins! Need " + HypixelFormat.commas((long) price);
                    d.swCoins -= (long) price;
                }
            }
        }
        if (item.rank != null && !item.rank.isEmpty()) {
            Rank r = CoreConfig.parseEnum(Rank.class, item.rank);
            if (r != null) ps.setRank(p, r, null);
        }
        for (String cmd : item.commands) {
            String line = cmd.replace("%player%", p.getName());
            if (line.startsWith("console:")) line = line.substring("console:".length()).trim();
            else if (line.startsWith("player:")) { p.performCommand(line.substring("player:".length()).trim()); continue; }
            try { Bukkit.dispatchCommand(Bukkit.getConsoleSender(), line); } catch (Throwable ignored) {}
        }
        p.sendMessage(ChatColor.GREEN + "You purchased " + item.name + ChatColor.GREEN + "!"
                + (infiniteMode ? ChatColor.GRAY + " (infinite store)" : ""));
        return null;
    }

    public long balance(Player p, String currency) {
        ProfileService ps = OpenHypixel.find(ProfileService.class);
        if (ps == null) return 0;
        try {
            if (!(ps instanceof ProfileServiceImpl)) return 0;
            ProfileData d = ((ProfileServiceImpl) ps).data(p);
            if ("sw".equals(currency)) return d.swCoins;
            return d.bwCoins;
        } catch (Throwable t) { return 0; }
    }

    public static Material material(String name, int data) {
        Material m = Material.matchMaterial(name == null ? "CHEST" : name);
        if (m == null) m = Material.matchMaterial("STAINED_GLASS_PANE");
        return m == null ? Material.CHEST : m;
    }
}
