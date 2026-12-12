package delvermp;

import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.items.Weapon;

/**
 * The other player, as the host's monsters see them. It is never in a level and never saved: the host
 * puts it in the game's "player" seat for the length of one monster's turn (see Monsters), so that
 * monster looks for, chases and swings at this player instead of the host's own.
 *
 * It takes no damage itself. What a monster does to it is written down, and sent to the game the real
 * player is in, which works out the damage with that player's own armour and luck.
 */
final class RemotePlayer extends Player {
    static final class Hit {
        /** True for an attack still to be rolled against armour; false for damage already decided. */
        final boolean roll;
        final int amount;
        final Weapon.DamageType type;

        Hit(boolean roll, int amount, Weapon.DamageType type) {
            this.roll = roll;
            this.amount = amount;
            this.type = type;
        }
    }

    final Array<Hit> hits = new Array<Hit>();

    RemotePlayer() {
        maxHp = 100;
        hp = maxHp;
        visiblityMod = 1f;
    }

    @Override
    public int damageRoll(int inAttack, Weapon.DamageType damageType, Entity instigator) {
        hits.add(new Hit(true, inAttack, damageType));
        return 1;   // "it landed", so the monster knocks back and draws blood here as it would
    }

    @Override
    public int takeDamage(int damage, Weapon.DamageType damageType, Entity instigator) {
        hits.add(new Hit(false, damage, damageType));
        return damage;
    }

    @Override
    public int GetArmorClass() {
        return 0;
    }

    @Override
    protected void UseArmor() {
    }
}
