package colony;

import mindustry.entities.units.AIController;
import mindustry.entities.units.BuildPlan;
import mindustry.gen.Building;
import mindustry.gen.Builderc;
import mindustry.gen.Call;
import mindustry.gen.Unit;
import mindustry.type.Item;
import mindustry.world.Tile;

import static mindustry.Vars.indexer;

/**
 * Pilote l'unité-cœur (Alpha, ou Evoke) uniquement pendant le lancement.
 * Construit la file de plans, sinon mine vers le cœur. Jamais laissé en place
 * une fois la base de départ posée.
 */
public class ColonyCoreAI extends AIController{
    private Item targetItem;
    private Tile ore;
    private boolean mining = true;

    @Override
    public boolean isLogicControllable(){
        return false;
    }

    @Override
    public void updateMovement(){
        if(unit == null || unit.dead) return;
        if(!ColonyAutopilot.coreDriveWanted()){
            unit.mineTile(null);
            return;
        }

        if(unit instanceof Builderc && ((Builderc)unit).isBuilding()){
            mining = true;
            unit.mineTile(null);
            Builderc builder = (Builderc)unit;
            BuildPlan plan = builder.buildPlan();
            if(plan != null && !unit.within(plan, Math.max(unit.type.buildRange * 0.85f, 40f))){
                moveTo(plan, unit.type.buildRange * 0.4f, 30f);
            }
            return;
        }

        Building core = unit.closestCore();
        if(core == null || !unit.canMine()){
            return;
        }

        if(!unit.validMine(unit.mineTile())){
            unit.mineTile(null);
        }

        if(mining){
            if(timer.get(timerTarget2, 90f) || targetItem == null){
                targetItem = ColonyAutopilot.preferredCoreMine();
                if(targetItem == null || !unit.canMine(targetItem)){
                    targetItem = unit.type.mineItems == null ? null : unit.type.mineItems.min(
                        i -> i != null && unit.canMine(i) && oreExists(i),
                        i -> core.items == null ? 0 : core.items.get(i)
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
            }else if(targetItem != null){
                if(timer.get(timerTarget3, 40f) || ore == null){
                    ore = null;
                    if(unit.type.mineFloor && indexer != null) ore = indexer.findClosestOre(unit, targetItem);
                    if(ore == null && unit.type.mineWalls && indexer != null) ore = indexer.findClosestWallOre(unit, targetItem);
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
            if(unit.within(core, Math.max(unit.type.range, 28f))){
                int amt = unit.stack().amount;
                Item item = unit.stack().item;
                if(item != null && core.acceptStack(item, amt, unit) > 0){
                    Call.transferItemTo(unit, item, amt, unit.x, unit.y, core);
                    ColonyAutopilot.noteMined(item, amt);
                }
                unit.clearItem();
                mining = true;
            }else{
                moveTo(core, unit.type.range / 2f);
            }
        }
    }

    private boolean oreExists(Item item){
        if(item == null || indexer == null || unit == null || unit.type == null) return false;
        return (unit.type.mineFloor && indexer.hasOre(item))
            || (unit.type.mineWalls && indexer.hasWallOre(item));
    }
}
