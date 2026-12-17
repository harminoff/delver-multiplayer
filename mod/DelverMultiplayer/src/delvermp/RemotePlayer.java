package delvermp;

import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Explosion;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.items.FusedBomb;
import com.interrupt.dungeoneer.entities.items.Weapon;
import com.interrupt.dungeoneer.statuseffects.StatusEffect;

/**
 * One other player, as the host's monsters see them (the host has one for each joiner). It is never in a
 * level's entity lists and never saved. The host puts it in the game's "player" seat for the length of one
 * monster's turn taken against that player (see Monsters), so that monster looks for, chases and swings at
 * them instead of the host's own; and in the level's spatial hash (JoinerHash) for the length of the turns
 * Monsters runs, so monsters bump into it and their arrows, spells and explosions hit it.
 *
 * It takes no damage itself. What is done to it is written down, and sent to the game the real player is
 * in, which works out the damage with that player's own armour and luck. So is what moves it (a monster's
 * knockback, the push of an explosion) and a status effect put on it: the real player's game does those by
 * its own rules too.
 */
final class RemotePlayer extends Player {
    /** How a hit came: a monster's own swing, something it shot or threw, or an explosion. */
    static final byte MELEE = 0, SHOT = 1, BLAST = 2;
    /**
     * Not hits, but kept in the same list so they reach the other game in the order they happened: a
     * monster's knockback after its swing (the game moves a player it hit only if the swing landed), a push
     * (an explosion's), and a status effect.
     */
    static final byte KNOCK = 3, SHOVE = 4, AFFLICT = 5;

    static final class Hit {
        /** True for an attack still to be rolled against armour; false for damage already decided. */
        final boolean roll;
        final int amount;
        final Weapon.DamageType type;
        final byte how;
        /** What did it, for the logs ("SKELETON", "arrow from ARCHER", ...). */
        final String by;

        /** KNOCK and SHOVE: the push. AFFLICT: x is how long the effect lasts, in the game's ticks. */
        final float x, y, z;
        /** AFFLICT: which effect (StatusEffect.StatusEffectType's ordinal). */
        final int effect;

        Hit(boolean roll, int amount, Weapon.DamageType type, byte how, String by) {
            this(roll, amount, type, how, by, 0f, 0f, 0f, -1);
        }

        Hit(boolean roll, int amount, Weapon.DamageType type, byte how, String by, float x, float y, float z, int effect) {
            this.roll = roll;
            this.amount = amount;
            this.type = type;
            this.how = how;
            this.by = by == null ? "" : by;
            this.x = x;
            this.y = y;
            this.z = z;
            this.effect = effect;
        }
    }

    final Array<Hit> hits = new Array<Hit>();
    /** Whose turn it is, set by Monsters before each entity it runs; only used to label hits. */
    String turnOf = "";
    /** The host's own player, who gets the experience for a monster that dies in a turn taken against this one. */
    Player credit;
    /** The player this stands in for (null for one that stands in for nobody in particular, as Fixtures' user). */
    final Peer peer;

    RemotePlayer() {
        this(null);
    }

    RemotePlayer(Peer peer) {
        this.peer = peer;
        maxHp = 100;
        hp = maxHp;
        visiblityMod = 1f;
        // Never ticks; the host's own player and its weapons never meet it either (see JoinerHash).
        isDynamic = true;
        isSolid = true;
        canStepUpOn = false;
    }

    @Override
    public int damageRoll(int inAttack, Weapon.DamageType damageType, Entity instigator) {
        hits.add(new Hit(true, inAttack, damageType, MELEE, turnOf));
        return 1;   // "it landed", so the monster knocks back and draws blood here as it would
    }

    @Override
    public int takeDamage(int damage, Weapon.DamageType damageType, Entity instigator) {
        hits.add(new Hit(false, damage, damageType, MELEE, turnOf));
        return damage;
    }

    /** A projectile, a thrown thing or an explosion. Player.hit would flash and shake the host's screen. */
    @Override
    public void hit(float projx, float projy, int damage, float knockback, Weapon.DamageType damageType, Entity instigator) {
        if (instigator instanceof Player) return;   // the players' weapons and spells don't hurt each other
        // A bomb a player threw hurts when it goes off, not by landing (a joiner's is the same: Flight.contact).
        if (instigator instanceof FusedBomb && instigator.owner == null) return;
        if (damage <= 0) return;   // the game takes nothing for nothing (not even a status effect)
        hits.add(new Hit(false, damage, damageType, instigator instanceof Explosion ? BLAST : SHOT, turnOf));
    }

    /**
     * A monster that lands a swing sets the speed of whoever it hit (its knockback). Called after each turn
     * taken against this player: a speed it was given is written down, and taken away again here.
     */
    void knocked() {
        if (xa == 0f && ya == 0f) return;
        hits.add(new Hit(false, 0, null, KNOCK, turnOf, xa, ya, 0f, -1));
        xa = 0f;
        ya = 0f;
    }

    /** Blown about by an explosion: written down; the real player's game pushes them by its own rule. */
    @Override
    public void applyPhysicsImpulse(Vector3 impulse) {
        if (impulse == null || (impulse.x == 0f && impulse.y == 0f && impulse.z == 0f)) return;
        hits.add(new Hit(false, 0, null, SHOVE, turnOf, impulse.x, impulse.y, impulse.z, -1));
    }

    /** A status effect (an explosion that slows or poisons): written down for the real player's game. */
    @Override
    public void addStatusEffect(StatusEffect newEffect) {
        if (newEffect == null || newEffect.statusEffectType == null) return;
        hits.add(new Hit(false, 0, null, AFFLICT, turnOf, newEffect.timer, 0f, 0f, newEffect.statusEffectType.ordinal()));
    }

    // Bumped into or stood on: none of it moves the real player.

    /** A monster dying in a turn taken against this player: counted as any death in the host's game (see Fight). */
    @Override
    public void addExperience(int e) {
        if (credit != null && credit != this) credit.addExperience(e);
    }

    @Override
    public void encroached(Entity hit) {
    }

    @Override
    public void encroached(Player player) {
    }

    @Override
    public void steppedOn(Entity e) {
    }

    @Override
    public int GetArmorClass() {
        return 0;
    }

    @Override
    protected void UseArmor() {
    }
}
