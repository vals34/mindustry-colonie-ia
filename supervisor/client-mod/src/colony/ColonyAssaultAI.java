package colony;

import arc.math.geom.Vec2;
import mindustry.Vars;
import mindustry.ai.Pathfinder;
import mindustry.entities.Units;
import mindustry.entities.units.AIController;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Teamc;
import mindustry.gen.Unit;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;

public final class ColonyAssaultAI extends AIController{
    private final ColonyQueen queen;
    private final Vec2 dest = new Vec2();
    private static boolean squadAttacking;

    public ColonyAssaultAI(ColonyQueen queen){
        this.queen = queen;
    }

    @Override
    public void updateTargeting(){
        if(unit == null || unit.dead) return;
        Teamc t = findBestCombatTarget();
        if(t != null && unit.dst(t) <= unit.range() * 1.15f){
            target = t;
            updateWeapons();
        }else{
            target = null;
            stopShooting();
        }
    }

    @Override
    public void updateMovement(){
        if(unit == null || unit.dead || queen == null) return;
        if(queen.ticks < 60) squadAttacking = false;

        // 1. Défense immédiate si un ennemi attaque notre cœur
        Teamc nearCoreEnemy = Units.closestEnemy(unit.team, queen.coreX, queen.coreY, 26f * 8f, u -> true);
        if(nearCoreEnemy != null && !squadAttacking){
            approach(nearCoreEnemy, Math.max(8f * 2.5f, unit.range() * 0.72f));
            faceTarget();
            return;
        }

        // 2. Mode Attaque (au moins un cœur ennemi existe)
        CoreBuild enemyCore = closestEnemyCore();
        if(enemyCore != null){
            int totalEnemyCores = countEnemyCores();
            int rallySize = unit.type.flying ? (totalEnemyCores >= 2 ? 12 : 9) : (totalEnemyCores >= 2 ? 8 : 10);
            int mySquad = countFriendlyCombatUnits();
            if(!squadAttacking && (mySquad >= rallySize || (mySquad >= 5 && queen.ticks > 8400))){
                squadAttacking = true;
            }else if(squadAttacking && mySquad <= 3){
                squadAttacking = false;
            }

            if(squadAttacking){
                if(!unit.type.flying){
                    // Unités terrestres (Daggers) : suivre le Pathfinder natif vers le cœur ennemi !
                    // Si une tourelle ou le cœur ennemi est à portée de tir, s'arrêter à portée optimale pour le détruire !
                    Teamc t = findBestCombatTarget();
                    if(t != null && unit.dst(t) <= unit.range() * 0.92f){
                        faceTarget();
                        return;
                    }
                    pathfind(Pathfinder.fieldCore);
                    faceTarget();
                    return;
                }else{
                    // Unités volantes (Flares) : plonger ensemble directement sur le cœur ennemi
                    approach(enemyCore, Math.max(8f * 2.5f, unit.range() * 0.72f));
                    faceTarget();
                    return;
                }
            }else{
                // Ralliement sûr près de notre propre cœur
                dest.set(queen.coreX, queen.coreY);
                if(unit.dst(dest) > 8f * 10f){
                    approach(dest, 8f * 6f);
                }
                return;
            }
        }

        // 3. Mode Survie : intercepte tout ennemi sur la carte
        Teamc anyEnemy = Units.closestEnemy(unit.team, queen.coreX, queen.coreY, 200f * 8f, u -> true);
        if(anyEnemy != null){
            if(!unit.type.flying && unit.dst(anyEnemy) > unit.range() * 1.1f){
                pathfind(Pathfinder.fieldCore);
            }else{
                approach(anyEnemy, Math.max(8f * 2.5f, unit.range() * 0.72f));
            }
            faceTarget();
        }else{
            dest.set(queen.coreX, queen.coreY);
            approach(dest, 8f * 10f);
        }
    }

    private Teamc findBestCombatTarget(){
        CoreBuild ec = closestEnemyCore();
        if(squadAttacking && ec != null && unit.dst(ec) <= unit.range() * 1.15f){
            return ec;
        }
        Teamc close = Units.closestEnemy(unit.team, unit.x, unit.y, unit.range() * 1.1f, u -> true);
        if(close != null) return close;
        if(Vars.indexer != null){
            Building turret = Units.findEnemyTile(unit.team, unit.x, unit.y, unit.range() * 1.05f,
                b -> b != null && b.block instanceof mindustry.world.blocks.defense.turrets.Turret);
            if(turret != null) return turret;
        }
        if(ec != null && unit.dst(ec) <= unit.range() * 1.15f) return ec;
        if(Vars.indexer != null){
            Building b = Units.findEnemyTile(unit.team, unit.x, unit.y, unit.range() * 1.05f, blk -> true);
            if(b != null) return b;
        }
        return null;
    }

    private void approach(arc.math.geom.Position pos, float range){
        if(pos == null) return;
        moveTo(pos, range);
        if(!unit.type.flying && unit.type.canBoost){
            unit.updateBoosting(unit.floorOn() != null && (unit.floorOn().isDeep() || unit.floorOn().damageTaken > 0f));
        }
    }

    private int countFriendlyCombatUnits(){
        if(Groups.unit == null) return 0;
        int c = 0;
        for(Unit u : Groups.unit){
            if(u == null || u.dead || u.team != unit.team) continue;
            if(u.controller() instanceof ColonyAssaultAI) c++;
        }
        return c;
    }

    private int countEnemyCores(){
        int c = 0;
        for(Team t : Team.all){
            if(t == unit.team || t.cores() == null) continue;
            c += t.cores().size;
        }
        return c;
    }

    private CoreBuild closestEnemyCore(){
        CoreBuild best = null;
        float bestD = Float.MAX_VALUE;
        for(Team t : Team.all){
            if(t == unit.team || t.cores() == null) continue;
            for(int i = 0; i < t.cores().size; i++){
                CoreBuild c = t.cores().get(i);
                if(c == null || !c.isValid()) continue;
                float d = unit.dst(c);
                if(d < bestD){
                    bestD = d;
                    best = c;
                }
            }
        }
        return best;
    }
}
