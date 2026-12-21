package colony;

import arc.math.geom.Vec2;
import mindustry.entities.Units;
import mindustry.entities.units.AIController;
import mindustry.gen.Building;
import mindustry.gen.Teamc;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;

/**
 * Essaim aérien (Flare, Horizon, Elude, Avert…) : éclaireurs, intercepteurs, raids.
 * Cible unités, bâtiments et cœurs ennemis ; se replie sous 25 % de PV.
 */
public class ColonyScoutAI extends AIController{
    private final ColonyQueen queen;
    private final Vec2 dest = new Vec2();
    private int patrolDir;
    private float patrolTimer;

    public ColonyScoutAI(ColonyQueen queen){
        this.queen = queen;
        this.patrolDir = (int)(Math.random() * 4);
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
            moveTo(dest, 8f * 6f);
            stopShooting();
            return;
        }

        float sight = Math.max(unit.range() * 2.2f, 8f * 18f);
        Teamc enemy = Units.closestEnemy(unit.team, unit.x, unit.y, sight, u -> true);
        if(enemy == null && mindustry.Vars.indexer != null){
            Building tile = mindustry.Vars.indexer.findEnemyTile(unit.team, unit.x, unit.y, sight, b -> true);
            if(tile != null) enemy = tile;
        }
        if(enemy != null){
            queen.depositPheromone(enemy.getX(), enemy.getY(), 1.2f);
            target = enemy;
        }

        int stance = queen.stance;
        if(stance == ColonyQueen.STANCE_DEFENSE){
            if(enemy != null){
                circleAttack(Math.max(8f, unit.range() * 0.72f));
                faceTarget();
            }else{
                dest.set(queen.coreX, queen.coreY);
                moveTo(dest, 8f * 10f);
            }
        }else if(stance == ColonyQueen.STANCE_RAID){
            Teamc core = closestEnemyCore();
            if(enemy != null && (core == null || unit.dst(enemy) < unit.range() * 1.4f)){
                target = enemy;
                circleAttack(Math.max(8f, unit.range() * 0.78f));
                faceTarget();
            }else if(core != null){
                target = core;
                if(unit.dst(core) < unit.range() * 1.15f){
                    circleAttack(Math.max(8f, unit.range() * 0.75f));
                }else{
                    moveTo(core, Math.max(8f, unit.range() * 0.65f));
                }
                faceTarget();
            }else{
                int dir = queen.strongestDir();
                if(dir < 0) dir = patrolDir;
                dest.set(queen.dirX(dir, 8f * 28f), queen.dirY(dir, 8f * 28f));
                moveTo(dest, 16f);
            }
        }else{
            if(enemy != null && unit.dst(enemy) < unit.range() * 2f){
                circleAttack(Math.max(8f, unit.range() * 0.75f));
                faceTarget();
            }else{
                int dir = queen.strongestDir();
                if(dir < 0){
                    patrolTimer++;
                    if(patrolTimer > 8f * 60f){
                        patrolDir = (patrolDir + 1) % 4;
                        patrolTimer = 0;
                    }
                    dir = patrolDir;
                }
                dest.set(queen.dirX(dir, 8f * 20f), queen.dirY(dir, 8f * 20f));
                moveTo(dest, 20f);
            }
        }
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
}
