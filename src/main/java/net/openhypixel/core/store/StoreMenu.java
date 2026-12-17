package net.openhypixel.core.store;

import net.openhypixel.core.HypixelFormat;
import net.openhypixel.core.gui.ItemBuilder;
import net.openhypixel.core.gui.Menu;
import net.openhypixel.core.store.StoreService.Product;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.ArrayList;
import java.util.List;

/** STORE.HYPIXEL.NET-style chest GUI: products, coin balance, real/infinite mode switch. */
public final class StoreMenu {
    private final StoreService store;

    public StoreMenu(StoreService store) { this.store = store; }

    public void open(Player p) {
        Menu m = new Menu(store.title, 6);
        for (int slot = 0; slot < 54; slot++) m.set(slot, pane(slot == 0 || slot == 8 || slot == 45 || slot == 53 ? 4 : 7));
        for (Product item : store.products()) {
            Material mat = StoreService.material(item.material, item.data);
            List<String> lore = new ArrayList<String>();
            for (String line : item.description) lore.add(ChatColor.translateAlternateColorCodes('&', line));
            lore.add("");
            if (store.isInfinite()) {
                lore.add(ChatColor.GREEN + "FREE " + ChatColor.GRAY + "(infinite store)");
            } else if (item.price <= 0) {
                lore.add(ChatColor.GREEN + "FREE");
            } else {
                String cur = "sw".equals(item.currency) ? "SkyWars Coins" : "Coins";
                lore.add(ChatColor.GRAY + "Price: " + ChatColor.GOLD + HypixelFormat.commas((long) item.price) + " " + cur);
            }
            lore.add(ChatColor.YELLOW + "Click to purchase!");
            ItemBuilder ib = new ItemBuilder(mat, item.amount, item.data).name(item.name).lore(lore.toArray(new String[0])).hideAll();
            m.set(item.slot, ib.build(), new Menu.Click() {
                @Override public void click(Player pl, ClickType type) {
                    String err = store.purchase(pl, item);
                    if (err != null) pl.sendMessage(err);
                    open(pl);
                }
            });
        }
        m.set(49, new ItemBuilder(Material.EMERALD).name(ChatColor.GOLD + "" + ChatColor.BOLD + "Your Coins")
                .lore(ChatColor.GRAY + "Bed Wars Coins: " + ChatColor.GOLD + HypixelFormat.commas(store.balance(p, "bw")),
                        ChatColor.GRAY + "SkyWars Coins: " + ChatColor.GOLD + HypixelFormat.commas(store.balance(p, "sw"))).build());
        final boolean inf = store.isInfinite();
        m.set(48, new ItemBuilder(inf ? Material.NETHER_STAR : Material.GOLD_INGOT)
                .name(ChatColor.GREEN + "Store Mode: " + (inf ? ChatColor.AQUA + "INFINITE" : ChatColor.GOLD + "REAL"))
                .lore(ChatColor.GRAY + "Current mode: " + (inf ? "infinite shopping (free)" : "real (coins)"),
                        ChatColor.YELLOW + "Click to toggle real / infinite").build(), new Menu.Click() {
                    @Override public void click(Player pl, ClickType type) {
                        if (!pl.isOp() && !pl.hasPermission("openhypixel.admin")) {
                            pl.sendMessage(ChatColor.RED + "You do not have permission to change the store mode.");
                            return;
                        }
                        store.setInfinite(!store.isInfinite());
                        open(pl);
                    }
                });
        m.set(50, new ItemBuilder(Material.EMERALD_BLOCK).name(ChatColor.GOLD + "" + ChatColor.BOLD
                        + HypixelFormat.storeAddress().toUpperCase(java.util.Locale.ROOT))
                .lore(ChatColor.GOLD + HypixelFormat.storeUrl()).build());
        m.open(p);
    }

    private static org.bukkit.inventory.ItemStack pane(int data) {
        return new ItemBuilder(Material.STAINED_GLASS_PANE, 1, data).name(" ").build();
    }
}
