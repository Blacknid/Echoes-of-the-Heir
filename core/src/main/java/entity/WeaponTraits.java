package entity;

/**
 * What makes one weapon feel different from another, from items.json.
 *
 * @param speed    how fast it swings, in percent ("swingSpeed")
 * @param reach    how far it reaches, in percent ("swingReach")
 * @param walk     how fast you walk while swinging, in percent of the usual ("swingWalk")
 * @param piercing a heavy hit ignores armour ("piercing")
 * @param heavy    every hit throws a monster out of its attack, even a steady one ("staggers")
 * @param burning  hits set monsters on fire ("burning")
 * @param shadow   the third hit, the attack out of a dash and the spin are repeated by a shadow ("shadowStrike")
 * @param dash     what an attack out of a dash does ("dashAttack")
 * @param thrown   how it flies when it is thrown ("throw")
 */
public record WeaponTraits(int speed, int reach, int walk, boolean piercing, boolean heavy, boolean burning, boolean shadow, DashAttack dash, ThrowStyle thrown) {

    public static final WeaponTraits PLAIN = new WeaponTraits(100, 100, 45, false, false, false, false, DashAttack.CUT, ThrowStyle.FAST);

    public WeaponTraits {
        speed = Math.max(40, Math.min(200, speed));
        reach = Math.max(50, Math.min(140, reach));
        walk = Math.max(0, Math.min(100, walk));
    }

    /** How long something takes with this weapon that takes so many ticks with a plain one. */
    int ticks(int plain) { return Math.max(1, Math.round(plain * 100f / speed)); }
}
