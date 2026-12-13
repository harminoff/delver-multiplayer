package delvermp;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.utils.Array;
import com.interrupt.dungeoneer.entities.Entity;
import com.interrupt.dungeoneer.entities.Explosion;
import com.interrupt.dungeoneer.entities.Monster;
import com.interrupt.dungeoneer.entities.Player;
import com.interrupt.dungeoneer.entities.Trap;
import com.interrupt.dungeoneer.entities.projectiles.Missile;
import com.interrupt.dungeoneer.entities.projectiles.Projectile;
import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Level;
import com.interrupt.dungeoneer.statuseffects.StatusEffect;
import com.interrupt.dungeoneer.tiles.Tile;

/**
 * Test-only behaviour for the monsters feature, used with Dev's options (DELVERMP_TEST). Its own options:
 *
 *   clear       host: empty each dungeon level of monsters as it is shared, and stop new ones coming, so
 *               the only monsters are the ones a test puts there
 *   doorsopen   host: open every closed, unlocked door of each dungeon level as it is shared (a test's flat
 *               run can have a closed door across it, which no monster sees past)
 *   hazardfor=N host: the joiner (by slot: 1, 2, 3) that spawn, blast and teletrap are put by; without it,
 *               the first other player
 *   spawn=NAME  host: once that player has stood still in a dungeon level for two seconds, put the monster
 *               NAME (from data/monsters.dat, any theme: MAGE, ARCHER, SKELETON, ...) two or three tiles from
 *               them over flat ground, nearer them than any other player
 *   spawnby=me  with spawn: put it by this player instead (nearer this player than any other)
 *   spawntoward with spawn: on the side of that player towards this one where it can (between them)
 *   spawnat=N   with spawn: up to N tiles away instead of three (the nearest free spot from N down to 2)
 *   spawnhp=N   with spawn: give it N health (so that it outlasts one player's hits)
 *   root        with spawn: keep the monster where it was put (so an archer keeps shooting from there)
 *   blast=N     (host) every five seconds, an explosion of strength N just beyond that player, on the side
 *               away from this player (a plain Explosion, not saved)
 *   blasteffect=TYPE  with blast: the explosion also puts the game's status effect TYPE (SLOW, POISON, ...;
 *               StatusEffect.StatusEffectType) on whoever it reaches, as some of the game's explosions do
 *   ail=TYPE    with spawn: put the game's status effect TYPE on the monster for a long while (BURNING, ...)
 *   teletrap    host: once that player has stood still in a dungeon level for two seconds, put the game's
 *               teleport trap (a Trap of type teleport, not sent to the joiners) where they stand
 *   beside=D    joiner: on loading a dungeon level, stand D tiles along from the host (with Dev's arena,
 *               in place of its two)
 *   hop=T:DX:DY joiner: T seconds after taking a dungeon level, step DX, DY tiles from where this player is
 *               (to the nearest open tile there), so the monsters have someone else to choose
 *
 * And while testing, the host logs every drop in its own health with the monsters and missiles near it at
 * that moment, and every two seconds the monster nearest the player the hazards are for and how close it is,
 * what has been sent to each joiner, and which player each monster near anyone goes for.
 */
final class HazardTest {
    private static final String[] THEMES = {"DUNGEON", "UNDEAD", "CAVE", "SEWER", "DEBUG", "BOSS", "SPECIAL", "SURPRISE"};

    private final Monsters monsters;
    private final boolean clear;
    private String spawn;
    private final boolean byMe;
    private final int spawnAt;
    private final int hazardFor;
    /** Missiles and projectiles seen in the level, by identity, for the logs. */
    private final java.util.Set<Entity> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Entity, Boolean>());
    /** Those still in flight. */
    private final Array<Entity> flying = new Array<Entity>();
    private final boolean root;
    private final int blast;
    private float blastClock;
    private Monster rooted;
    private float rootX, rootY;
    private final String beside;
    private final StatusEffect.StatusEffectType blastEffect = effectType("blasteffect"), ail = effectType("ail");
    private boolean teleTrap = Dev.has("teletrap");
    /** hop=T:DX:DY (joiner), and the clock since this game took a dungeon level. */
    private final float[] hop = numbers("hop");
    private boolean hopped;
    private float joinClock = -1f;
    private Level joinLevel;

    private int lastHp = -1;
    private float clock, still;
    private float lastX = Float.NaN, lastY;
    private float closest = Float.MAX_VALUE;
    private int hostLost;

    private HazardTest(Monsters monsters) {
        this.monsters = monsters;
        clear = Dev.has("clear");
        spawn = Dev.value("spawn");
        byMe = "me".equals(Dev.value("spawnby"));
        spawnAt = Dev.value("spawnat") == null ? 3 : Integer.parseInt(Dev.value("spawnat"));
        hazardFor = Dev.value("hazardfor") == null ? -1 : Integer.parseInt(Dev.value("hazardfor"));
        beside = Dev.value("beside");
        root = Dev.has("root");
        blast = Dev.value("blast") == null ? 0 : Integer.parseInt(Dev.value("blast"));
    }

    /** Null unless this is a test game (DELVERMP_TEST is set). */
    static HazardTest ifWanted(Monsters monsters) {
        String wanted = System.getenv("DELVERMP_TEST");
        return wanted == null || wanted.trim().isEmpty() ? null : new HazardTest(monsters);
    }

    private static boolean inDungeon(Level level) {
        return level.levelName != null && level.levelName.startsWith("Dungeon");
    }

    void levelShared(Game game, boolean hosting) {
        Level level = game.level;
        if (!inDungeon(level)) return;
        if (hosting && clear) {
            int cleared = 0;
            for (Entity entity : level.entities) {
                if (entity instanceof Monster && entity.isActive) {
                    entity.isActive = false;   // the game's loop takes it away, without loot or experience
                    cleared++;
                }
            }
            level.spawnMonsters = false;
            Main.log("test: cleared " + cleared + " monsters from " + level.levelName + " and stopped new ones");
        }
        if (hosting && Dev.has("doorsopen")) {
            int opened = 0;
            for (Entity entity : level.entities) {
                if (!(entity instanceof com.interrupt.dungeoneer.entities.Door) || !entity.isActive) continue;
                com.interrupt.dungeoneer.entities.Door door = (com.interrupt.dungeoneer.entities.Door) entity;
                if (door.isLocked || door.doorState != com.interrupt.dungeoneer.entities.Door.DoorState.CLOSED) continue;
                door.doOpen(false);
                opened++;
            }
            Main.log("test: opened " + opened + " doors in " + level.levelName);
        }
        if (!hosting && beside != null) {
            Player me = game.player;
            float hostX = me.x - (Dev.has("arena") ? 2f : 0f);
            me.x = hostX + Float.parseFloat(beside);
            Main.log("test: standing " + beside + " along from the host at " + me.x + ", " + me.y);
        }
    }

    /** Host: the joiner the hazards are put by (hazardfor=N, else the first other player), or null. */
    private Peer aimed() {
        Main main = monsters.main;
        if (hazardFor < 0) return main.firstPeer();
        return main.peer(hazardFor);
    }

    /** Joiner, every frame of a shared level. */
    void joinFrame(Game game) {
        if (hop == null || hopped || hop.length < 3) return;
        Level level = game.level;
        if (!inDungeon(level)) return;
        if (joinLevel != level) {
            joinLevel = level;
            joinClock = 0f;
        }
        joinClock += Gdx.graphics.getDeltaTime();
        if (joinClock < hop[0]) return;
        hopped = true;
        Player me = game.player;
        float fromX = me.x, fromY = me.y;
        if (standNear(level, me, (int) Math.floor(me.x + hop[1]), (int) Math.floor(me.y + hop[2]))) {
            Main.log("test: hopped from " + round(fromX) + ", " + round(fromY) + " to " + round(me.x) + ", " + round(me.y));
        } else {
            Main.log("test: nowhere open to hop to near " + round(me.x + hop[1]) + ", " + round(me.y + hop[2]));
        }
    }

    /** On the open tile nearest (x, y), at about the height of the floor there. */
    private static boolean standNear(Level level, Player player, int x, int y) {
        Tile wanted = level.getTileOrNull(x, y);
        float floor = wanted != null ? wanted.floorHeight : player.z - 0.5f;
        for (int ring = 0; ring <= 6; ring++) {
            for (int dx = -ring; dx <= ring; dx++) {
                for (int dy = -ring; dy <= ring; dy++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != ring) continue;
                    Tile tile = level.getTileOrNull(x + dx, y + dy);
                    if (tile == null || !tile.IsFree() || tile.isWater() || Math.abs(tile.floorHeight - floor) > 0.5f) continue;
                    if (level.checkEntityCollision(x + dx + 0.5f, y + dy + 0.5f, tile.floorHeight + 0.5f, 0.3f) != null) continue;
                    player.x = x + dx + 0.5f;
                    player.y = y + dy + 0.5f;
                    player.z = tile.floorHeight + 0.5f;
                    player.xa = player.ya = 0f;
                    return true;
                }
            }
        }
        return false;
    }

    /** Host, every frame while together, after the monsters' turns and before their hits are sent. */
    void frame(Game game) {
        float delta = Gdx.graphics.getDeltaTime();
        Level level = game.level;
        Player me = game.player;
        Peer aim = aimed();
        if (aim == null || !aim.here()) return;
        float otherX = aim.x(), otherY = aim.y();
        String them = aim.toString();
        traceHostHealth(level, me, otherX, otherY, them);
        if (rooted != null && rooted.isActive && rooted.isAlive()) {
            rooted.x = rootX;
            rooted.y = rootY;
            rooted.xa = rooted.ya = 0f;
        }
        for (int i = flying.size - 1; i >= 0; i--) {
            Entity entity = flying.get(i);
            boolean gone = !entity.isActive || !level.entities.contains(entity, true);
            if (!gone && Math.abs(entity.xa) + Math.abs(entity.ya) + Math.abs(entity.za) > 0.0001f) continue;
            Main.log("test: the " + entity.getClass().getSimpleName() + " from " + ((Monster) entity.owner).name + " ended at " + round(entity.x) + ", " + round(entity.y)
                    + ", height " + round(entity.z) + " (" + round((float) Math.hypot(entity.x - otherX, entity.y - otherY)) + " from " + them + ", "
                    + round((float) Math.hypot(entity.x - me.x, entity.y - me.y)) + " from me)" + (gone ? "" : ", stopped there"));
            flying.removeIndex(i);
        }

        boolean steady = !Float.isNaN(lastX) && Math.abs(otherX - lastX) < 0.01f && Math.abs(otherY - lastY) < 0.01f;
        still = steady && inDungeon(level) ? still + delta : 0f;
        if (spawn != null && still > 2f && put(level, me, aim)) spawn = null;
        if (teleTrap && still > 2f) {
            teleTrap = false;
            Trap trap = new Trap();
            trap.trapType = Trap.TrapType.teleport;
            trap.x = otherX;
            trap.y = otherY;
            trap.z = level.getTile((int) otherX, (int) otherY).getFloorHeight(otherX, otherY) + 0.5f;
            trap.persists = false;
            level.SpawnEntity(trap);
            Main.log("test: put a teleport trap under " + them + " at " + round(otherX) + ", " + round(otherY));
        }
        lastX = otherX;
        lastY = otherY;
        if (blast > 0 && inDungeon(level) && still > 2f && (blastClock += delta) > 5f) {
            blastClock = 0f;
            blast(level, me, otherX, otherY, them);
        }

        Monster nearest = null;
        float nearestAt = Float.MAX_VALUE;
        for (Entity entity : level.entities) {
            if ((entity instanceof Projectile || entity instanceof Missile) && entity.owner instanceof Monster && seen.add(entity)) {
                Main.log("test: " + ((Monster) entity.owner).name + " let fly a " + entity.getClass().getSimpleName() + " at " + round(entity.x) + ", " + round(entity.y)
                        + ", height " + round(entity.z) + " (" + round((float) Math.hypot(entity.x - otherX, entity.y - otherY)) + " from " + them + ")");
                flying.add(entity);
            }
            if (!(entity instanceof Monster) || !entity.isActive || !((Monster) entity).isAlive()) continue;
            float d = (float) Math.hypot(entity.x - otherX, entity.y - otherY);
            if (d < nearestAt) {
                nearestAt = d;
                nearest = (Monster) entity;
            }
        }
        if (nearest != null && nearestAt < 3f) closest = Math.min(closest, nearestAt);

        clock += delta;
        if (clock < 2f) return;
        clock = 0f;
        StringBuilder line = new StringBuilder("test: host health " + me.hp + " (lost " + hostLost + " in all); sent so far:");
        for (Peer peer : monsters.main.peers()) {
            int[] sent = monsters.sentTo(peer);
            line.append(" to ").append(peer).append(' ').append(sent[RemotePlayer.MELEE]).append(" swings, ").append(sent[RemotePlayer.SHOT])
                    .append(" missile hits, ").append(sent[RemotePlayer.BLAST]).append(" explosion hits").append(monsters.inPlay(peer) ? ";" : " (not in play);");
        }
        if (nearest != null) {
            line.append(" nearest monster to ").append(them).append(": ").append(nearest.name).append(" at ").append(round(nearestAt))
                    .append(" (gap between their boxes ").append(round(gap(nearest, otherX, otherY))).append(")")
                    .append(", ").append(round((float) Math.hypot(nearest.x - me.x, nearest.y - me.y))).append(" from me")
                    .append(", closest so far ").append(closest == Float.MAX_VALUE ? "-" : String.valueOf(round(closest)))
                    .append(nearest.alerted ? ", alerted" : ", not alerted")
                    .append(level.canSeeIncludingDoors(nearest.x, nearest.y, otherX, otherY, 17f) ? ", in sight of them" : ", out of their sight")
                    .append(nearest.hostile ? "" : ", not hostile").append(nearest.isActive ? "" : ", not active")
                    .append(", its turn runs against ").append(against(nearest));
            line.append(" [").append(insides(nearest)).append("]");
        } else {
            line.append(" no monsters alive");
        }
        Main.log(line.toString());
        logTargets(level, me);
    }

    /** "player 2 (Ben)" or "me": whom the monster's last turn went for. */
    private String against(Monster monster) {
        Peer target = monsters.targetOf(monster);
        return target == null ? "me" : target.toString();
    }

    /** Which player each living monster within eight tiles of anyone goes for, with how far each player is. */
    private void logTargets(Level level, Player me) {
        java.util.List<Peer> peers = monsters.main.peers();
        if (peers.size() < 2) return;   // with two players the line above says it all
        for (Entity entity : level.entities) {
            if (!(entity instanceof Monster) || !entity.isActive || !((Monster) entity).isAlive()) continue;
            Monster monster = (Monster) entity;
            float nearestAny = (float) Math.hypot(monster.x - me.x, monster.y - me.y);
            StringBuilder away = new StringBuilder("me " + round(nearestAny));
            for (Peer peer : peers) {
                if (!peer.here()) continue;
                float d = (float) Math.hypot(monster.x - peer.x(), monster.y - peer.y());
                nearestAny = Math.min(nearestAny, d);
                away.append(", ").append(peer).append(' ').append(round(d));
            }
            if (nearestAny > 8f) continue;
            Main.log("test: " + monster.name + " at " + round(monster.x) + ", " + round(monster.y) + " goes for " + against(monster) + "; away from: " + away);
        }
    }

    private void blast(Level level, Player me, float otherX, float otherY, String them) {
        float dx = otherX - me.x, dy = otherY - me.y;
        float length = Math.max((float) Math.hypot(dx, dy), 0.001f);
        float x = otherX + dx / length * 0.6f, y = otherY + dy / length * 0.6f;
        Explosion explosion = new Explosion(x, y, level.getTile((int) x, (int) y).getFloorHeight(x, y) + 0.5f, 0.05f, 1.5f);
        explosion.damage = blast;
        explosion.persists = false;
        if (blastEffect != null) {
            explosion.applyStatusEffect = StatusEffect.getStatusEffect(blastEffect);
            explosion.applyStatusEffectChance = 1f;
        }
        // Not yet: the game's loop is about to run, before the host's hazards. It goes off next frame.
        explosion.skipTick = true;
        level.SpawnEntity(explosion);
        Main.log("test: an explosion of " + blast + " at " + round(x) + ", " + round(y) + ", " + round((float) Math.hypot(x - otherX, y - otherY))
                + " from " + them + " and " + round((float) Math.hypot(x - me.x, y - me.y)) + " from me");
    }

    private static StatusEffect.StatusEffectType effectType(String option) {
        String value = Dev.value(option);
        if (value == null) return null;
        try {
            return StatusEffect.StatusEffectType.valueOf(value.toUpperCase());
        } catch (IllegalArgumentException unknown) {
            Main.log("test: " + option + "=" + value + " is not one of the game's status effects");
            return null;
        }
    }

    /** "T:DX:DY" as numbers, or null when the option is not given. */
    private static float[] numbers(String option) {
        String value = Dev.value(option);
        if (value == null || value.trim().isEmpty()) return null;
        String[] parts = value.split(":");
        float[] out = new float[parts.length];
        try {
            for (int i = 0; i < parts.length; i++) out[i] = Float.parseFloat(parts[i].trim());
        } catch (NumberFormatException bad) {
            Main.log("test: " + option + "=" + value + " is not T:DX:DY");
            return null;
        }
        return out;
    }

    /** For finding out why a monster does not attack: some of its private state. */
    private static String insides(Monster monster) {
        StringBuilder out = new StringBuilder();
        for (String name : new String[] {"attacktimer", "stuntime", "playerdist", "postAttackMoveWaitTimer", "stuckWanderTimer", "attackAnimation", "attackTarget"}) {
            try {
                java.lang.reflect.Field field = Monster.class.getDeclaredField(name);
                field.setAccessible(true);
                Object value = field.get(monster);
                if (value instanceof com.interrupt.dungeoneer.gfx.animation.SpriteAnimation) value = ((com.interrupt.dungeoneer.gfx.animation.SpriteAnimation) value).playing ? "playing" : "still";
                else if (value instanceof Entity) value = value.getClass().getSimpleName();
                else if (value instanceof Float) value = round((Float) value);
                out.append(out.length() == 0 ? "" : " ").append(name).append('=').append(value);
            } catch (Throwable e) {
                out.append(' ').append(name).append("=?");
            }
        }
        return out.append(" z=").append(round(monster.z)).toString();
    }

    /** Logs any drop in the host's health, with what was near it at the time. */
    private void traceHostHealth(Level level, Player me, float otherX, float otherY, String them) {
        if (lastHp >= 0 && me.hp < lastHp) {
            hostLost += lastHp - me.hp;
            StringBuilder line = new StringBuilder("test: host lost " + (lastHp - me.hp) + " health (" + lastHp + " to " + me.hp + "); near me:");
            int found = 0;
            for (Entity entity : level.entities) {
                if (!entity.isActive) continue;
                float mine = (float) Math.hypot(entity.x - me.x, entity.y - me.y);
                if (mine > 2.5f) continue;
                float theirs = (float) Math.hypot(entity.x - otherX, entity.y - otherY);
                if (entity instanceof Monster) {
                    Monster monster = (Monster) entity;
                    line.append(' ').append(monster.name).append(" (").append(round(mine)).append(" from me, ").append(round(theirs))
                            .append(" from ").append(them).append(", its turn ran against ").append(against(monster))
                            .append(monster.isAlive() ? "" : ", dying").append(");");
                    found++;
                } else if (entity instanceof Projectile || entity instanceof Missile) {
                    Entity owner = entity.owner;
                    line.append(' ').append(entity.getClass().getSimpleName()).append(" from ")
                            .append(owner instanceof Monster ? ((Monster) owner).name : owner == null ? "nobody" : owner.getClass().getSimpleName())
                            .append(" (").append(round(mine)).append(" from me);");
                    found++;
                }
            }
            if (found == 0) line.append(" nothing");
            Main.log(line.toString());
        }
        lastHp = me.hp;
    }

    /**
     * The monster asked for, two or three tiles from whoever it is meant for (the aimed joiner, or with
     * spawnby=me this player), over flat ground, nearer them than any other player in this level.
     */
    private boolean put(Level level, Player me, Peer aim) {
        float forX = byMe ? me.x : aim.x(), forY = byMe ? me.y : aim.y();
        // Everyone else: this player, or the aimed joiner, and every other joiner here.
        Array<float[]> others = new Array<float[]>();
        others.add(byMe ? new float[] {aim.x(), aim.y()} : new float[] {me.x, me.y});
        for (Peer peer : monsters.main.peers()) {
            if (peer != aim && peer.here()) others.add(new float[] {peer.x(), peer.y()});
        }
        // spawntoward: towards this player (or, with spawnby=me, towards the aimed joiner).
        float elseX = others.get(0)[0], elseY = others.get(0)[1];
        int ox = (int) forX, oy = (int) forY;
        float floor = level.getTile(ox, oy).floorHeight;
        int[][] ways = {{1, 0}, {0, 1}, {0, -1}, {-1, 0}, {1, 1}, {-1, 1}, {1, -1}, {-1, -1}};
        if (Dev.has("spawntoward")) {
            // The ways towards the other player first.
            final float tx = elseX - forX, ty = elseY - forY;
            java.util.Arrays.sort(ways, new java.util.Comparator<int[]>() {
                @Override
                public int compare(int[] a, int[] b) {
                    return Float.compare((b[0] * tx + b[1] * ty) / (float) Math.hypot(b[0], b[1]), (a[0] * tx + a[1] * ty) / (float) Math.hypot(a[0], a[1]));
                }
            });
        }
        boolean toward = Dev.has("spawntoward");
        int tries = (spawnAt - 1) * ways.length;
        for (int t = 0; t < tries; t++) {
            // Towards the other player: one way after another, furthest first. Otherwise: furthest first, any way.
            int far = toward ? spawnAt - t % (spawnAt - 1) : spawnAt - t / ways.length;
            int[] way = toward ? ways[t / (spawnAt - 1)] : ways[t % ways.length];
            boolean clearRun = true;
            for (int step = 1; step <= far && clearRun; step++) {
                Tile tile = level.getTile(ox + way[0] * step, oy + way[1] * step);
                clearRun = tile.IsFree() && !tile.isWater() && Math.abs(tile.floorHeight - floor) < 0.26f;
            }
            float x = ox + way[0] * far + 0.5f, y = oy + way[1] * far + 0.5f;
            if (!clearRun) continue;
            boolean nearest = true;
            for (float[] other : others) {
                if (Math.hypot(x - forX, y - forY) >= Math.hypot(x - other[0], y - other[1])) nearest = false;
            }
            if (!nearest) continue;
            if (level.checkEntityCollision(x, y, floor + 0.5f, 0.3f) != null) continue;
            // Where it can see them past doors (a test's flat run can have a closed door across it).
            if (!level.canSeeIncludingDoors(x, y, forX, forY, 17f)) continue;
            Monster monster = null;
            for (String theme : THEMES) {
                monster = Game.GetMonsterManager().GetMonster(theme, spawn);
                if (monster != null) break;
            }
            if (monster == null) {
                Main.log("test: no monster called " + spawn);
                spawn = null;
                return false;
            }
            monster.x = x;
            monster.y = y;
            monster.z = level.getTile((int) x, (int) y).getFloorHeight(x, y) + 0.5f;
            if (Dev.value("spawnhp") != null) monster.hp = monster.maxHp = Integer.parseInt(Dev.value("spawnhp"));
            level.SpawnEntity(monster);
            if (ail != null) {
                StatusEffect effect = StatusEffect.getStatusEffect(ail);
                effect.timer = 100000f;
                monster.addStatusEffect(effect);
                Main.log("test: put " + ail + " on the " + monster.name);
            }
            if (root) {
                rooted = monster;
                rootX = x;
                rootY = y;
            }
            Main.log("test: put " + monster.name + " at " + x + ", " + y + ", " + round((float) Math.hypot(x - aim.x(), y - aim.y()))
                    + " from " + aim + " and " + round((float) Math.hypot(x - me.x, y - me.y)) + " from me");
            return true;
        }
        return false;
    }

    /** How far apart the monster's collision box and a player's are, side to side (0 = touching). */
    private static float gap(Monster monster, float otherX, float otherY) {
        float side = monster.collision.x + 0.2f;   // a player's box is 0.2 each way
        return Math.max(Math.abs(monster.x - otherX), Math.abs(monster.y - otherY)) - side;
    }

    private static float round(float value) {
        return Math.round(value * 100f) / 100f;
    }
}
