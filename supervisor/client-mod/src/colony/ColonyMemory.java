package colony;

import mindustry.world.blocks.logic.MemoryBlock;

import java.lang.reflect.Field;

/**
 * Accès aux Memory Cells v160.8 : le tableau public {@code memory} a disparu,
 * remplacé par {@code numberMemory}/{@code objectMemory} privés.
 */
public final class ColonyMemory{
    private static Field numbers;
    private static Field objects;
    private static boolean resolved;

    private ColonyMemory(){
    }

    private static void resolve(){
        if(resolved) return;
        resolved = true;
        try{
            Class<?> c = MemoryBlock.MemoryBuild.class;
            numbers = c.getDeclaredField("numberMemory");
            numbers.setAccessible(true);
            objects = c.getDeclaredField("objectMemory");
            objects.setAccessible(true);
        }catch(Throwable t){
            numbers = null;
            objects = null;
        }
    }

    public static double[] snapshot(MemoryBlock.MemoryBuild mb){
        if(mb == null) return null;
        resolve();
        if(numbers == null) return null;
        try{
            double[] src = (double[])numbers.get(mb);
            if(src == null) return null;
            double[] out = new double[src.length];
            System.arraycopy(src, 0, out, 0, src.length);
            return out;
        }catch(Throwable t){
            return null;
        }
    }

    public static double get(MemoryBlock.MemoryBuild mb, int index){
        double[] s = snapshot(mb);
        if(s == null || index < 0 || index >= s.length) return 0;
        return s[index];
    }

    public static int length(MemoryBlock.MemoryBuild mb){
        double[] s = snapshot(mb);
        return s == null ? 0 : s.length;
    }
}
