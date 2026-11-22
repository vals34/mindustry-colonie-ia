package colony;

import arc.math.geom.Vec2;
import mindustry.entities.Units;
import mindustry.entities.units.AIController;
import mindustry.gen.Teamc;

/**
 * Essaim aérien (Flare, Elude, Avert…) : éclaireurs, intercepteurs, raids.
 * Circulent, déposent des phéromones, se replient sous 30 % de PV.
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

        if(unit.health < unit.maxHealth * 0.3f && (queen.coreX != 0 || queen.coreY != 0)){
            dest.set(queen.coreX, queen.coreY);
            moveTo(dest, 8f * 6f);
            stopShooting();
            return;
        }

        Teamc enemy = Units.closestEnemy(unit.team, unit.x, unit.y, unit.range() * 1.8f, u -> true);
        if(enemy != null){
            queen.depositPheromone(enemy.getX(), enemy.getY(), 1.2f);
            target = enemy;
        }

        int stance = queen.stance;
        if(stance == ColonyQueen.STANCE_DEFENSE){
            if(enemy != null){
                circleAttack(Math.max(8f, unit.range() * 0.7f));
            }else{
                dest.set(queen.coreX, queen.coreY);
                moveTo(dest, 8f * 10f);
            }
        }else if(stance == ColonyQueen.STANCE_RAID){
            int dir = queen.strongestDir();
            if(dir < 0) dir = patrolDir;
            if(enemy != null){
                circleAttack(Math.max(8f, unit.range() * 0.8f));
            }else{
                dest.set(queen.dirX(dir, 8f * 28f), queen.dirY(dir, 8f * 28f));
                moveTo(dest, 16f);
            }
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
            if(enemy != null && unit.dst(enemy) < unit.range() * 2f){
                circleAttack(Math.max(8f, unit.range() * 0.75f));
            }else{
                dest.set(queen.dirX(dir, 8f * 22f), queen.dirY(dir, 8f * 22f));
                moveTo(dest, 20f);
            }
        }
    }
}
