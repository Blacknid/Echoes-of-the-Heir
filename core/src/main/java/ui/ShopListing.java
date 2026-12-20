package ui;

/**
 * One entry in an NPC's shop stock (see {@code entity.Entity#shopItems}), built by
 * {@code data.NPCFactory} from the "shop.items" block in npcs.json.
 */
public class ShopListing {
    public final String itemId;   // ItemFactory id
    public final int price;       // coins the PLAYER pays to buy this
    public final int maxStock;    // -1 = infinite, otherwise starting/max count
    /** What else it takes, item id and how many: a forge. Empty in an ordinary shop. */
    public final java.util.Map<String, Integer> needs = new java.util.LinkedHashMap<>();
    public int stock;             // remaining count; ignored (never decremented) when maxStock < 0

    public ShopListing(String itemId, int price, int maxStock) {
        this.itemId = itemId;
        this.price = price;
        this.maxStock = maxStock;
        this.stock = maxStock;
    }

    /** "iron_ore:3, ink_heart:1" */
    public ShopListing needing(String list) {
        if (list == null || list.isBlank()) return this;
        for (String part : list.split(",")) {
            String[] p = part.trim().split(":");
            try { needs.put(p[0].trim(), p.length > 1 ? Integer.parseInt(p[1].trim()) : 1); }
            catch (NumberFormatException e) { System.out.println("Shop: cannot read '" + part + "' of " + itemId); }
        }
        return this;
    }

    public boolean canPay(entity.Player p) {
        if (p.coin < price) return false;
        for (var n : needs.entrySet()) if (p.countOf(n.getKey()) < n.getValue()) return false;
        return true;
    }

    public boolean infinite() { return maxStock < 0; }
    public boolean inStock()  { return infinite() || stock > 0; }
}
