package colony;

import mindustry.entities.units.AIController;
import mindustry.gen.Building;
import mindustry.gen.Call;
import mindustry.gen.Unit;
import mindustry.type.Item;
import mindustry.world.Tile;

import static mindustry.Vars.indexer;

/**
 * Mineur fourmi (Mono et équivalents). Dépôt au cœur, item préféré de la reine.
 */
public class ColonyMinerAI extends AIController{
    private boolean mining = true;
    private Item targetItem;
    private Tile ore;
    private final ColonyQueen queen;

    public ColonyMinerAI(ColonyQueen queen){
        this.queen = queen;
    }

    @Override
    public boolean isLogicControllable(){
        return false;
    }

    @Override
    public void updateMovement(){
        if(queen != null && queen.paused){
            unit.mineTile(null);
            return;
        }
        Building core = unit.closestCore();
        if(!unit.canMine() || core == null) return;

        if(!unit.validMine(unit.mineTile())){
            unit.mineTile(null);
        }

        if(mining){
            if(timer.get(timerTarget2, 60 * 2) || targetItem == null){
                Item pref = queen != null ? queen.preferredOre() : null;
                if(pref != null && unit.canMine(pref) && oreExists(pref)){
                    targetItem = pref;
                }else if(unit.type.mineItems != null){
                    targetItem = unit.type.mineItems.min(
                        i -> oreExists(i) && unit.canMine(i),
                        i -> core.items != null ? core.items.get(i) : 0
                    );
                }
            }

            if(targetItem != null && core.acceptStack(targetItem, 1, unit) == 0){
                unit.clearItem();
                unit.mineTile(null);
                return;
            }

            if(unit.stack().amount >= unit.type.itemCapacity || (targetItem != null && !unit.acceptsItem(targetItem))){
                mining = false;
            }else{
                if(timer.get(timerTarget3, 45) && targetItem != null){
                    ore = null;
                    if(unit.type.mineFloor) ore = indexer.findClosestOre(unit, targetItem);
                    if(ore == null && unit.type.mineWalls) ore = indexer.findClosestWallOre(unit, targetItem);
                }
                if(ore != null){
                    moveTo(ore, unit.type.mineRange / 2f, 20f);
                    if(unit.within(ore, unit.type.mineRange) && unit.validMine(ore)){
                        unit.mineTile(ore);
                    }
                }
            }
        }else{
            unit.mineTile(null);
            if(unit.stack().amount == 0){
                mining = true;
                return;
            }
            if(unit.within(core, Math.max(unit.type.range, 24f))){
                int amt = unit.stack().amount;
                Item item = unit.stack().item;
                if(core.acceptStack(item, amt, unit) > 0){
                    Call.transferItemTo(unit, item, amt, unit.x, unit.y, core);
                    if(queen != null) queen.recordDelivery(amt);
                }
                unit.clearItem();
                mining = true;
            }else{
                moveTo(core, unit.type.range / 2f);
            }
        }

        if(!unit.type.flying){
            unit.updateBoosting(unit.type.mineFloor && unit.floorOn() != null
                && (unit.floorOn().isDeep() || unit.floorOn().damageTaken > 0f));
        }
    }

    private boolean oreExists(Item item){
        if(item == null || indexer == null) return false;
        return (unit.type.mineFloor && indexer.hasOre(item))
            || (unit.type.mineWalls && indexer.hasWallOre(item));
    }

    @Override
    public void unit(Unit unit){
        super.unit(unit);
    }
}
