package colony;

import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.entities.Units;
import mindustry.entities.units.AIController;
import mindustry.entities.units.BuildPlan;
import mindustry.game.Teams;
import mindustry.gen.Building;
import mindustry.gen.Builderc;
import mindustry.gen.Call;
import mindustry.gen.Groups;
import mindustry.gen.Teamc;
import mindustry.gen.Unit;
import mindustry.type.Item;
import mindustry.type.ItemStack;
import mindustry.world.Build;
import mindustry.world.Tile;
import mindustry.world.blocks.ConstructBlock;
import mindustry.world.blocks.defense.Wall;
import mindustry.world.blocks.defense.turrets.ItemTurret;
import mindustry.world.blocks.defense.turrets.Turret;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.blocks.units.UnitFactory;

import static mindustry.Vars.indexer;

/**
 * Pilote l'unité-cœur (Alpha, ou Evoke).
 * En mode AUTONOMOUS : combat défensif proche du cœur, ravitaillement munitions d'urgence,
 * construction des plans (avec minage si ressources manquantes), reconstruction des blocs détruits,
 * ravitaillement usines et minage continu vers le cœur.
 */
public class ColonyCoreAI extends AIController{
    private Item targetItem;
    private Tile ore;
    private boolean mining = true;
    private Building deliverTarget;
    private Item deliverItem;
    private int deliverTicks;
    private Teamc combatTarget;

    @Override
    public boolean isLogicControllable(){
        return false;
    }

    @Override
    public void updateTargeting(){
        if(combatTarget != null && !invalid(combatTarget)){
            target = combatTarget;
            updateWeapons();
            return;
        }
        // Même pendant un ravitaillement ou construction, tirer sur tout ennemi à portée d'arme !
        if(unit != null && !unit.dead && ColonyAutopilot.isAutonomous()){
            Teamc close = Units.closestEnemy(unit.team, unit.x, unit.y, unit.range() * 1.05f, u -> true);
            if(close != null){
                target = close;
                updateWeapons();
                return;
            }
        }
        target = null;
        stopShooting();
    }

    @Override
    public void updateMovement(){
        if(unit == null || unit.dead) return;
        combatTarget = null;
        if(!ColonyAutopilot.coreDriveWanted()){
            unit.mineTile(null);
            stopShooting();
            return;
        }

        Building core = unit.closestCore();
        boolean autonomous = ColonyAutopilot.isAutonomous();
        boolean hasPlan = unit instanceof Builderc && ((Builderc)unit).plans() != null && !((Builderc)unit).plans().isEmpty();
        BuildPlan currentPlan = hasPlan ? ((Builderc)unit).buildPlan() : null;
        boolean buildingDefense = currentPlan != null && currentPlan.block != null
            && (currentPlan.block instanceof Turret || currentPlan.block instanceof Wall);

        // 0. PRIORITÉ ABSOLUE : ravitailler toute tourelle presque vide (< 12 munitions) AVANT de combattre !
        //    8 Duos (288 DPS) + 6 Scatters (480 DPS) >> 1 Alpha (25 DPS) !
        boolean finishLastStragglers = !ColonyTerrain.isAttackMap() && ColonyControl.queen.ticks > 3800 && countEnemiesAlive() > 0 && countEnemiesAlive() <= 3
            && core != null && Units.closestEnemy(unit.team, core.x, core.y, 24f * 8f, u -> true) == null;
        if(autonomous && !buildingDefense && !finishLastStragglers && core != null && core.items != null && (deliverTarget instanceof ItemTurret.ItemTurretBuild || anyTurretLowAmmo(core))){
            if(stepTurretAmmoDelivery(core)){
                unit.updateBuilding = false;
                unit.mineTile(null);
                return;
            }
        }

        // 1. Défense d'urgence du cœur en mode autonome (tire et kite les ennemis proches)
        if(autonomous && !buildingDefense && core != null){
            boolean allTurretsLoaded = !anyTurretLowAmmo(core);
            boolean huntStragglers = finishLastStragglers
                || (!ColonyTerrain.isAttackMap() && allTurretsLoaded && !hasPlan && ColonyMason.count(Blocks.duo) >= 4 && ColonyControl.queen.ticks > 2800);
            float guardRadius = huntStragglers ? 99999f : 38f * 8f;
            Teamc threat = Units.closestEnemy(unit.team, core.x, core.y, guardRadius, u -> true);
            if(threat == null && huntStragglers && Groups.unit != null){
                float bd = Float.MAX_VALUE;
                for(Unit eu : Groups.unit){
                    if(eu != null && !eu.dead && eu.team != unit.team){
                        float d = unit.dst2(eu);
                        if(d < bd){ bd = d; threat = eu; }
                    }
                }
            }
            if(threat == null){
                threat = Units.closestEnemy(unit.team, unit.x, unit.y, Math.max(unit.range() * 1.4f, 14f * 8f), u -> true);
            }
            if(threat != null){
                // Si une tourelle est vide et qu'on a du cuivre, la charger d'abord si déjà en cours
                if(deliverTarget == null || !(deliverTarget instanceof ItemTurret.ItemTurretBuild)){
                    unit.mineTile(null);
                    unit.updateBuilding = false;
                    combatTarget = threat;
                    target = threat;
                    moveTo(threat, Math.max(8f * 3f, unit.range() * 0.55f), 10f);
                    faceTarget();
                    return;
                }
            }
        }

        // 1b. Raid unité-cœur si carte d'attaque sans charbon constructible (ex: rayon de protection ennemi)
        if(autonomous && !hasPlan && ColonyBotBrain.shouldCoreUnitRaid()){
            mindustry.world.blocks.storage.CoreBlock.CoreBuild ec = null;
            float bestD = Float.MAX_VALUE;
            for(mindustry.game.Team t : mindustry.game.Team.all){
                if(t == unit.team || t.cores() == null) continue;
                for(int i = 0; i < t.cores().size; i++){
                    mindustry.world.blocks.storage.CoreBlock.CoreBuild c = t.cores().get(i);
                    if(c != null && c.isValid() && unit.dst(c) < bestD){
                        bestD = unit.dst(c);
                        ec = c;
                    }
                }
            }
            if(ec != null){
                unit.mineTile(null);
                unit.updateBuilding = false;
                combatTarget = ec;
                target = ec;
                moveTo(ec, Math.max(8f * 3f, unit.range() * 0.78f), 12f);
                faceTarget();
                return;
            }
        }

        // 2. Ravitaillement d'urgence des tourelles vides (toujours actif si une tourelle est vide ou menace !)
        if(autonomous && core != null && core.items != null && (!buildingDefense || ColonyControl.queen.threat >= 1)){
            if(stepTurretAmmoDelivery(core)){
                unit.updateBuilding = false;
                unit.mineTile(null);
                return;
            }
        }

        // 2b. Ravitaillement prioritaire des usines d'unités (Silicium / Plomb) même si des plans non-défensifs attendent !
        if(autonomous && !buildingDefense && core != null && core.items != null && (deliverTarget instanceof UnitFactory.UnitFactoryBuild || anyFactoryHungry(core))){
            if(stepFactoryDelivery(core)){
                unit.updateBuilding = false;
                unit.mineTile(null);
                return;
            }
        }

        // 3. Construction des plans en file (purge les plans invalides et évite le blocage en tête de file)
        if(hasPlan && currentPlan != null){
            Builderc bldr = (Builderc)unit;
            // Purger un plan devenu invalide (et qui n'est pas déjà en cours de construction)
            if(!currentPlan.breaking && currentPlan.block != null && Vars.world != null){
                Tile pt = Vars.world.tile(currentPlan.x, currentPlan.y);
                boolean inProgress = pt != null && pt.build instanceof ConstructBlock.ConstructBuild;
                if(!inProgress && !Build.validPlaceIgnoreUnits(currentPlan.block, unit.team, currentPlan.x, currentPlan.y, currentPlan.rotation, true, true)){
                    bldr.plans().removeFirst();
                    currentPlan = bldr.buildPlan();
                    hasPlan = currentPlan != null;
                }
            }
            if(hasPlan && currentPlan != null){
                boolean affordable = canBuildPlanNow(currentPlan);
                if(!affordable && bldr.plans().size > 1){
                    // Faire tourner la file si un autre plan derrière est finançable
                    bldr.plans().removeFirst();
                    bldr.plans().addLast(currentPlan);
                    currentPlan = bldr.buildPlan();
                    affordable = canBuildPlanNow(currentPlan);
                }
                if(affordable){
                    unit.updateBuilding = true;
                    mining = true;
                    clearDelivery();
                    unit.mineTile(null);
                    if(!unit.within(currentPlan, Math.max(unit.type.buildRange * 0.85f, 40f))){
                        moveTo(currentPlan, unit.type.buildRange * 0.4f, 30f);
                    }
                    return;
                }else{
                    // Pas assez de ressources pour ce plan : suspendre la construction et aller miner !
                    unit.updateBuilding = false;
                }
            }
        }else{
            unit.updateBuilding = true;
        }

        // 4. Reconstruction des bâtiments détruits (team.data().plans) en mode autonome
        if(autonomous && !hasPlan && unit instanceof Builderc && ((Builderc)unit).canBuild() && timer.get(timerTarget4, 30f)){
            if(queueNearestDestroyed((Builderc)unit)){
                unit.updateBuilding = true;
                unit.mineTile(null);
                return;
            }
        }

        // 5. Ravitaillement d'urgence des usines d'unités (silicium / plomb / cuivre) ou collecte silicium/graphite
        if(autonomous && !hasPlan && core != null && core.items != null){
            if(stepFactoryDelivery(core) || stepCrafterPickup(core) || stepSmelterAssist(core)){
                unit.mineTile(null);
                return;
            }
        }

        if(core == null || !unit.canMine()){
            return;
        }

        if(!unit.validMine(unit.mineTile())){
            unit.mineTile(null);
        }

        // 6. Minage continu vers le cœur
        if(mining){
            if(timer.get(timerTarget2, 60f) || targetItem == null){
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
                targetItem = null;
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

    private boolean canBuildPlanNow(BuildPlan plan){
        if(plan == null || plan.breaking || plan.block == null) return true;
        Tile t = Vars.world == null ? null : Vars.world.tile(plan.x, plan.y);
        if(t != null && t.build instanceof ConstructBlock.ConstructBuild) return true;
        return ColonyMason.canAfford(plan.block);
    }

    private boolean queueNearestDestroyed(Builderc builder){
        try{
            Teams.TeamData data = unit.team.data();
            if(data == null || data.plans == null || data.plans.isEmpty()) return false;
            Teams.BlockPlan best = null;
            float bestD = Float.MAX_VALUE;
            for(int i = 0; i < data.plans.size; i++){
                Teams.BlockPlan bp = data.plans.get(i);
                if(bp == null || bp.removed || bp.block == null) continue;
                if(!ColonyMason.canAfford(bp.block)) continue;
                if(!Build.validPlaceIgnoreUnits(bp.block, unit.team, bp.x, bp.y, bp.rotation, true, true)) continue;
                float d = unit.dst2(bp.x * 8f, bp.y * 8f);
                if(d < bestD){
                    bestD = d;
                    best = bp;
                }
            }
            if(best == null) return false;
            builder.addBuild(new BuildPlan(best.x, best.y, best.rotation, best.block, best.config));
            return true;
        }catch(Throwable ignored){
            return false;
        }
    }

    private void clearDelivery(){
        deliverTarget = null;
        deliverItem = null;
        deliverTicks = 0;
    }

    private boolean executeDelivery(Building core){
        if(deliverTarget == null) return false;
        deliverTicks++;
        if(!deliverTarget.isValid() || deliverTarget.dead() || deliverTicks > 140){
            clearDelivery();
            return false;
        }
        if(unit.stack().amount > 0 && unit.stack().item == deliverItem){
            if(unit.within(deliverTarget, Math.max(unit.type.range, 36f))){
                int accept = deliverTarget.acceptStack(deliverItem, unit.stack().amount, unit);
                if(accept > 0){
                    Call.transferItemTo(unit, deliverItem, accept, unit.x, unit.y, deliverTarget);
                }
                unit.clearItem();
                clearDelivery();
                return true;
            }else{
                moveTo(deliverTarget, 20f);
                return true;
            }
        }else{
            if(unit.stack().amount > 0 && unit.stack().item != deliverItem){
                if(unit.within(core, Math.max(unit.type.range, 32f))){
                    Call.transferItemTo(unit, unit.stack().item, unit.stack().amount, unit.x, unit.y, core);
                    unit.clearItem();
                }else{
                    moveTo(core, 20f);
                    return true;
                }
            }
            if(core.items.get(deliverItem) < 8){
                clearDelivery();
                return false;
            }
            if(unit.within(core, Math.max(unit.type.range, 32f))){
                int want = Math.min(unit.type.itemCapacity, core.items.get(deliverItem));
                if(want > 0){
                    Call.takeItems(core, deliverItem, want, unit);
                }
                return true;
            }else{
                moveTo(core, 20f);
                return true;
            }
        }
    }

    private boolean stepTurretAmmoDelivery(Building core){
        if(deliverTarget instanceof ItemTurret.ItemTurretBuild){
            return executeDelivery(core);
        }
        if(deliverTarget != null || Groups.build == null) return false;
        if(!timer.get(timerTarget, 12f)) return false;

        ItemTurret.ItemTurretBuild bestTurret = null;
        Item bestAmmo = null;
        int lowestAmmo = Integer.MAX_VALUE;
        for(Building b : Groups.build){
            if(b == null || !b.isValid() || b.team != unit.team) continue;
            if(b instanceof ItemTurret.ItemTurretBuild){
                ItemTurret.ItemTurretBuild tb = (ItemTurret.ItemTurretBuild)b;
                if(tb.totalAmmo >= 24) continue;
                Item ammo = b.block == Blocks.scatter ? Items.lead : Items.copper;
                if(ammo != null && core.items.get(ammo) >= 10 && tb.acceptStack(ammo, 1, unit) > 0){
                    if(tb.totalAmmo < lowestAmmo){
                        lowestAmmo = tb.totalAmmo;
                        bestTurret = tb;
                        bestAmmo = ammo;
                    }
                }
            }
        }
        if(bestTurret != null){
            deliverTarget = bestTurret;
            deliverItem = bestAmmo;
            deliverTicks = 0;
            return executeDelivery(core);
        }
        if(false) for(Building b : Groups.build){
            if(b == null || !b.isValid() || b.team != unit.team) continue;
            if(b instanceof ItemTurret.ItemTurretBuild){
                ItemTurret.ItemTurretBuild tb = (ItemTurret.ItemTurretBuild)b;
                if(tb.totalAmmo >= 18) continue;
                Item ammo = b.block == Blocks.scatter ? Items.lead : Items.copper;
                if(ammo != null && core.items.get(ammo) >= 10 && tb.acceptStack(ammo, 1, unit) > 0){
                    deliverTarget = b;
                    deliverItem = ammo;
                    deliverTicks = 0;
                    return executeDelivery(core);
                }
            }
        }
        return false;
    }

    private boolean anyFactoryHungry(Building core){
        if(Groups.build == null || core == null || core.items == null) return false;
        for(Building b : Groups.build){
            if(b == null || !b.isValid() || b.team != unit.team) continue;
            if(b instanceof UnitFactory.UnitFactoryBuild){
                UnitFactory.UnitFactoryBuild uf = (UnitFactory.UnitFactoryBuild)b;
                UnitFactory fact = (UnitFactory)b.block;
                if(uf.currentPlan < 0 || uf.currentPlan >= fact.plans.size) continue;
                ItemStack[] req = fact.plans.get(uf.currentPlan).requirements;
                if(req == null || b.items == null) continue;
                for(ItemStack s : req){
                    if(s == null || s.item == null) continue;
                    if(b.items.get(s.item) < s.amount && core.items.get(s.item) >= Math.min(10, s.amount) && b.acceptStack(s.item, 1, unit) > 0){
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean stepFactoryDelivery(Building core){
        if(deliverTarget instanceof UnitFactory.UnitFactoryBuild){
            return executeDelivery(core);
        }
        if(deliverTarget != null || Groups.build == null) return false;

        for(Building b : Groups.build){
            if(b == null || !b.isValid() || b.team != unit.team) continue;
            if(b instanceof UnitFactory.UnitFactoryBuild){
                UnitFactory.UnitFactoryBuild uf = (UnitFactory.UnitFactoryBuild)b;
                UnitFactory fact = (UnitFactory)b.block;
                if(uf.currentPlan < 0 || uf.currentPlan >= fact.plans.size) continue;
                ItemStack[] req = fact.plans.get(uf.currentPlan).requirements;
                if(req == null || b.items == null) continue;
                for(ItemStack s : req){
                    if(s == null || s.item == null) continue;
                    if(b.items.get(s.item) < s.amount * 2 && core.items.get(s.item) >= 10 && b.acceptStack(s.item, 1, unit) > 0){
                        deliverTarget = b;
                        deliverItem = s.item;
                        deliverTicks = 0;
                        return executeDelivery(core);
                    }
                }
            }
        }
        return false;
    }

    private boolean stepCrafterPickup(Building core){
        if(deliverTarget != null || Groups.build == null) return false;
        // Si un four à silicium ou presse à graphite a des produits en attente et que le cœur en manque, Alpha les ramène
        for(Building b : Groups.build){
            if(b == null || !b.isValid() || b.team != unit.team) continue;
            if(!(b.block instanceof GenericCrafter) || b.items == null) continue;
            GenericCrafter gc = (GenericCrafter)b.block;
            if(gc.outputItem == null || gc.outputItem.item == null) continue;
            Item out = gc.outputItem.item;
            if(b.items.get(out) >= 4 && core.items.get(out) < 120 && core.acceptStack(out, 1, unit) > 0){
                if(unit.stack().amount > 0 && unit.stack().item == out){
                    if(unit.within(core, Math.max(unit.type.range, 32f))){
                        Call.transferItemTo(unit, out, unit.stack().amount, unit.x, unit.y, core);
                        unit.clearItem();
                    }else{
                        moveTo(core, 20f);
                    }
                    return true;
                }
                if(unit.stack().amount > 0 && unit.stack().item != out){
                    if(unit.within(core, Math.max(unit.type.range, 32f))){
                        Call.transferItemTo(unit, unit.stack().item, unit.stack().amount, unit.x, unit.y, core);
                        unit.clearItem();
                    }else{
                        moveTo(core, 20f);
                    }
                    return true;
                }
                if(unit.within(b, Math.max(unit.type.range, 36f))){
                    int take = Math.min(unit.type.itemCapacity, b.items.get(out));
                    if(take > 0) Call.takeItems(b, out, take, unit);
                    return true;
                }else{
                    moveTo(b, 20f);
                    return true;
                }
            }
        }
        return false;
    }

    private int countEnemiesAlive(){
        if(Groups.unit == null) return 0;
        int c = 0;
        for(Unit eu : Groups.unit){
            if(eu != null && !eu.dead && eu.team != unit.team) c++;
        }
        return c;
    }

    private boolean anyTurretLowAmmo(Building core){
        if(core == null || core.items == null || Groups.build == null) return false;
        for(Building b : Groups.build){
            if(b == null || !b.isValid() || b.team != unit.team) continue;
            if(b instanceof ItemTurret.ItemTurretBuild){
                ItemTurret.ItemTurretBuild tb = (ItemTurret.ItemTurretBuild)b;
                if(tb.totalAmmo >= 6) continue;
                Item ammo = b.block == Blocks.scatter ? Items.lead : Items.copper;
                if(ammo != null && core.items.get(ammo) >= 12 && tb.acceptStack(ammo, 1, unit) > 0){
                    return true;
                }
            }
        }
        return false;
    }

    private boolean stepSmelterAssist(Building core){
        if(deliverTarget != null || Groups.build == null) return false;
        for(Building b : Groups.build){
            if(b == null || !b.isValid() || b.team != unit.team || b.block != Blocks.siliconSmelter) continue;
            if(b.items == null || b.power == null || b.power.status < 0.3f) continue;
            if(b.items.get(Items.coal) < 3 && core.items.get(Items.coal) >= 10 && b.acceptStack(Items.coal, 1, unit) > 0){
                deliverTarget = b;
                deliverItem = Items.coal;
                deliverTicks = 0;
                return executeDelivery(core);
            }
            if(b.items.get(Items.sand) < 4 && core.items.get(Items.sand) >= 10 && b.acceptStack(Items.sand, 1, unit) > 0){
                deliverTarget = b;
                deliverItem = Items.sand;
                deliverTicks = 0;
                return executeDelivery(core);
            }
        }
        return false;
    }

    private boolean oreExists(Item item){
        if(item == null || indexer == null) return false;
        if(unit.type.mineFloor && indexer.hasOre(item)) return true;
        return unit.type.mineWalls && indexer.hasWallOre(item);
    }
}
