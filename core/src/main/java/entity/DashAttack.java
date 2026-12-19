package entity;

/** What an attack out of a dash does. Every weapon has one ("dashAttack" in items.json); without it, it cuts through. */
public enum DashAttack {
    /** Through everybody to the other side. */
    CUT("cut", 2.4f, 1.6f, 8, 14, 13, 21, 1.6f, 180),
    /** A short step and two quick stabs. */
    STAB("stab", 1.25f, 0f, 5, 15, 15, 19, 0.85f, 120),
    /** A jump that ends at the first one in the way, and hits all around. */
    SLAM("slam", 2.6f, 0f, 14, 28, 26, 34, 1.6f, 240),
    /** A cut that leaves burning ground behind. */
    FIRE("fire", 2.8f, 1.6f, 9, 15, 14, 22, 1.3f, 240),
    /** Gone, and there again behind the nearest one. */
    SHADOW_STEP("shadowStep", 2.4f, 1.6f, 6, 18, 17, 24, 1.6f, 180);

    final String id;
    final float length, further;            // tiles; the second to come out behind somebody
    final int travels, chain, free, end;    // ticks: on the way, until the next swing, until walking off, until it is over
    final float damage;                     // times a plain hit
    final int rests;                        // ticks before the next one

    DashAttack(String id, float length, float further, int travels, int chain, int free, int end, float damage, int rests) {
        this.id = id;
        this.length = length;
        this.further = further;
        this.travels = travels;
        this.chain = chain;
        this.free = free;
        this.end = end;
        this.damage = damage;
        this.rests = rests;
    }

    /** Whether the blade points ahead all the way, and leaves a streak. */
    boolean thrusts() { return this == CUT || this == FIRE || this == STAB; }

    public static DashAttack of(String id) {
        for (DashAttack d : values()) if (d.id.equals(id)) return d;
        return CUT;
    }
}
