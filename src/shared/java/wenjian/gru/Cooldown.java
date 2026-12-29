package wenjian.gru;

import java.util.*;

/** No tick or network polling. Expiry is checked only on another interaction. */
final class Cooldown<K> {
    private final LinkedHashMap<K,Long> until=new LinkedHashMap<>();
    private final int capacity;
    Cooldown(int capacity){this.capacity=capacity;}
    boolean blocked(K key,long now){
        Long end=until.get(key);
        if(end==null)return false;
        if(end>now)return true;
        until.remove(key);return false;
    }
    void put(K key,long now,long duration){
        until.remove(key);
        if(duration>0)until.put(key,now+duration);
        if(until.size()>capacity)until.remove(until.keySet().iterator().next());
    }
    void clear(){until.clear();}
}
