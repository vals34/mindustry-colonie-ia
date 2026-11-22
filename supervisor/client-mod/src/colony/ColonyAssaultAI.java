package colony;

import arc.math.geom.Vec2;
import mindustry.ai.Pathfinder;
import mindustry.entities.Units;
import mindustry.entities.units.AIController;
import mindustry.gen.Building;
import mindustry.gen.Teamc;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;

/**
 * Unités au sol (Stell, Locus, Merui, Dagger…) : défense du cœur, assaut,
 * sans marche arrière forcée (moveTo / pathfind). Merui profite du pathfinding legs.
 */
public class ColonyAssaultAI extends AIController{
    private final ColonyQueen queen;
    private final Vec2 dest = new Vec2();

    public ColonyAssaultAI(ColonyQueen queen){
        this.queen = queen;
    }

    @Override
    public boolean isLogicControllable(){
        return false;
    }

    @Override
    public void updateMovement(){
        if(queen == null || queen.paused){
            stopShooting();
            return;
        }
        if(unit.dead) return;

        if(unit.health < unit.maxHealth * 0.25f && (queen.coreX != 0 || queen.coreY != 0)){
            dest.set(queen.coreX, queen.coreY);
            approach(dest, 8f * 8f);
            stopShooting();
            return;
        }

        float sight = Math.max(unit.range() * 2f, 8f * 16f);
        Teamc enemy = Units.closestEnemy(unit.team, unit.x, unit.y, sight, u -> true);
        if(enemy == null && VarsIndexerSafe()){
            Building tile = mindustry.Vars.indexer.findEnemyTile(unit.team, unit.x, unit.y, sight, b -> true);
            if(tile != null) enemy = tile;
        }
        if(enemy != null){
            queen.depositPheromone(enemy.getX(), enemy.getY(), 1.3f);
            target = enemy;
        }

        int stance = queen.stance;
        if(stance == ColonyQueen.STANCE_DEFENSE){
            if(enemy != null && unit.dst(enemy) < unit.range() * 2.2f){
                approach(enemy, Math.max(8f, unit.range() * 0.65f));
                faceTarget();
            }else{
                dest.set(queen.coreX, queen.coreY);
                approach(dest, 8f * 8f);
            }
        }else if(stance == ColonyQueen.STANCE_RAID){
            if(enemy != null){
                approach(enemy, Math.max(8f, unit.range() * 0.7f));
                faceTarget();
            }else{
                Teamc core = closestEnemyCore();
                if(core != null){
                    approach(core, 8f * 4f);
                }else{
                    int dir = queen.strongestDir();
                    if(dir < 0) dir = ColonyQueen.DIR_N;
                    dest.set(queen.dirX(dir, 8f * 24f), queen.dirY(dir, 8f * 24f));
                    approach(dest, 16f);
                }
            }
        }else{
            if(enemy != null && unit.dst(enemy) < unit.range() * 1.8f){
                approach(enemy, Math.max(8f, unit.range() * 0.7f));
                faceTarget();
            }else{
                dest.set(queen.coreX, queen.coreY);
                approach(dest, 8f * 12f);
            }
        }

        if(!unit.type.flying && unit.type.canBoost){
            unit.updateBoosting(unit.floorOn() != null && (unit.floorOn().isDeep() || unit.floorOn().damageTaken > 0f));
        }
    }

    private void approach(arc.math.geom.Position pos, float range){
        if(pos == null) return;
        // fieldCore mène au cœur allié : on ne l'utilise que pour un repli.
        boolean towardsOwnCore = queen != null && pos.getX() == queen.coreX && pos.getY() == queen.coreY;
        if(!unit.isFlying() && !unit.type.omniMovement && towardsOwnCore && unit.dst(pos) > range + 8f * 6f){
            try{
                pathfind(Pathfinder.fieldCore);
                return;
            }catch(Throwable ignored){
            }
        }
        moveTo(pos, range);
    }

    private Teamc closestEnemyCore(){
        CoreBuild best = null;
        float bestD = Float.MAX_VALUE;
        for(mindustry.game.Team t : mindustry.game.Team.all){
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

    private static boolean VarsIndexerSafe(){
        return mindustry.Vars.indexer != null;
    }
}
