package wenjian.gru;

import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.WrittenBookContent;
import wenjian.gru.DocumentPolicy.Cover;
import static net.minecraft.core.component.DataComponents.*;

/** Only this stack changes. Vanilla supplies written book stacking and generation rules. */
public final class Books {
    private static final String TAG="WenjianGRU";
    private Books(){}

    private static CompoundTag binding(ItemStack item){
        var data=item.get(CUSTOM_DATA);
        return data!=null&&data.contains(TAG)?data.copyTag().getCompound(TAG):null;
    }
    public static Cover cover(ItemStack item){
        if(!item.is(Items.BOOK)&&!item.is(Items.WRITTEN_BOOK))return null;
        var tag=binding(item);
        if(tag==null||!tag.contains("cover",Tag.TAG_STRING))return null;
        try{return Cover.valueOf(tag.getString("cover"));}catch(IllegalArgumentException invalid){return null;}
    }
    static boolean blank(ItemStack item){return item.is(Items.BOOK)&&cover(item)!=null;}
    static boolean named(ItemStack item){return item.has(CUSTOM_NAME);}
    static boolean plain(ItemStack item){
        if(!item.is(Items.BOOK)||item.getCount()!=1)return false;
        var tag=binding(item);
        if(tag!=null&&(tag.size()!=1||cover(item)==null))return false;
        for(var change:item.getComponentsPatch().entrySet()){
            var key=change.getKey();
            if(change.getValue().isEmpty())return false;
            if(key==CUSTOM_NAME||key==REPAIR_COST)continue;
            if(key==CUSTOM_DATA&&tag!=null&&item.get(CUSTOM_DATA).size()==1)continue;
            if(key==MAX_STACK_SIZE&&tag!=null&&item.getMaxStackSize()==1)continue;
            return false;
        }
        return true;
    }
    static UUID id(ItemStack item){
        if(!item.is(Items.WRITTEN_BOOK)||cover(item)==null||!item.has(WRITTEN_BOOK_CONTENT))return null;
        var tag=binding(item);
        return tag.hasUUID("id")?tag.getUUID("id"):null;
    }
    public static boolean handles(ItemStack item){return plain(item)||id(item)!=null;}

    private static void mark(ItemStack item,Cover type,UUID id){
        var tag=new CompoundTag();
        tag.putString("cover",type.name());
        if(id!=null)tag.putUUID("id",id);
        CustomData.update(CUSTOM_DATA,item,data->data.put(TAG,tag));
    }
    static ItemStack styled(ItemStack item,Cover type){
        if(!plain(item))throw new IllegalArgumentException();
        var out=item.copy();
        if(type==null){
            out.remove(CUSTOM_DATA);
            out.set(MAX_STACK_SIZE,Items.BOOK.getDefaultInstance().getMaxStackSize());
        }else{
            mark(out,type,null);
            out.set(MAX_STACK_SIZE,1);
        }
        return out;
    }
    static ItemStack signed(ItemStack item,Cover type,Library.Edition edition,String author){
        if(!plain(item)||!named(item)||!edition.policy().accepts(type,edition.ref().pages()))
            throw new IllegalArgumentException();
        var result=new ItemStack(Items.WRITTEN_BOOK);
        String title=edition.policy().confidential()?type.title:item.getHoverName().getString();
        int end=Math.min(title.length(),WrittenBookContent.TITLE_MAX_LENGTH);
        if(end>0&&Character.isHighSurrogate(title.charAt(end-1)))end--;
        result.set(WRITTEN_BOOK_CONTENT,new WrittenBookContent(Filterable.passThrough(title.substring(0,end)),author,0,
                List.of(Filterable.passThrough(Component.literal("请手持本册，在原服务器打开《文件》。"))),true));
        mark(result,type,edition.key());
        return result;
    }
}
