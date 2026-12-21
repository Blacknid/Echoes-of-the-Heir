package entity;

/** How a weapon flies when it is thrown. Every weapon has one ("throw" in items.json). */
public enum ThrowStyle {
    /** A light thing that does not get far. */
    LIGHT("light", 4f, 10f, 1.2f, 1f),
    /** Fast and straight; what a weapon does that says nothing. */
    FAST("fast", 5f, 14f, 1.3f, 1f),
    /** Armour does not count. */
    PIERCE("pierce", 5f, 11.5f, 1.3f, 1f),
    /** Slow; throws them far back, breaks cracked walls, and the ground shakes where it comes down. */
    HEAVY("heavy", 4.5f, 8f, 1.5f, 2.2f),
    /** Burning ground behind it. */
    FIRE("fire", 5f, 11f, 1.2f, 1f),
    /** Through everybody in the way. */
    THROUGH("through", 5.5f, 12f, 1.1f, 0.6f),
    /** The longest way, and it breaks off attacks. */
    FAR("far", 7f, 12f, 1.25f, 1f),
    /** Through everybody, and it comes back when it is called, whoever calls. */
    OATH("oath", 6.5f, 13f, 1.2f, 0.6f);

    final String id;
    final float tiles, speed, damage, push;     // how far, pixels each tick, times a plain hit, times the usual push

    ThrowStyle(String id, float tiles, float speed, float damage, float push) {
        this.id = id;
        this.tiles = tiles;
        this.speed = speed;
        this.damage = damage;
        this.push = push;
    }

    boolean goesThrough() { return this == THROUGH || this == OATH; }

    public static ThrowStyle of(String id) {
        for (ThrowStyle t : values()) if (t.id.equals(id)) return t;
        return FAST;
    }
}
