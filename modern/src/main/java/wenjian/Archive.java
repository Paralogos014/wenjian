package wenjian;

import net.minecraft.core.UUIDUtil;
import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.resources.Identifier;
import wenjian.reader.Shelf;

/** A physical copy carries only a random handle, never the actual filename or note contents. */
final class Archive extends SavedData {
    private final Map<UUID,Entry> books=new HashMap<>();
    static final SavedDataType<Archive> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath("wenjian", "library"), Archive::new,
            CompoundTag.CODEC.xmap(tag -> load(tag, null), value -> value.save(new CompoundTag(), null)));
    static Archive get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }
    static final class Entry {
        final Shelf.Ref pdf;
        final String[] leaves;
        String signature="";
        long version;
        Entry(Shelf.Ref file){
            pdf=file;
            leaves=new String[file==null?12:0];
            Arrays.fill(leaves,"");
        }
        int count(){return pdf==null?12:pdf.pages();}
        boolean writable(){return pdf==null&&signature.isEmpty();}
    }
    static UUID id(ItemStack stack) {
        CustomData data=stack.get(DataComponents.CUSTOM_DATA);
        if (data==null)return null;
        var tag=data.copyTag();
        return tag.read("WenjianCopy", UUIDUtil.CODEC).orElse(null);
    }
    Entry find(UUID id){return books.get(id);}
    Entry bind(ItemStack stack,Shelf.Ref file) {
        if (stack.getCount()!=1||id(stack)!=null)throw new IllegalStateException();
        var id=UUID.randomUUID();
        var entry=new Entry(file);
        books.put(id,entry);
        CustomData.update(DataComponents.CUSTOM_DATA,stack,t->t.store("WenjianCopy", UUIDUtil.CODEC, id));
        setDirty();
        return entry;
    }

    public CompoundTag save(CompoundTag tag,HolderLookup.Provider lookups) {
        ListTag list=new ListTag();
        books.forEach((key,entry)->{
            CompoundTag row=new CompoundTag();
            row.store("id", UUIDUtil.CODEC, key);
            if(entry.pdf!=null) {
                row.putString("file",entry.pdf.file());row.putString("digest",entry.pdf.digest());row.putInt("pages",entry.count());
            } else {
                row.putString("author",entry.signature);
                for(int i=0;i<12;i++)row.putString("p"+i,entry.leaves[i]);
            }
            list.add(row);
        });
        tag.put("books",list);
        return tag;
    }
    static Archive load(CompoundTag tag,HolderLookup.Provider lookups) {
        var store=new Archive();
        var list=tag.getListOrEmpty("books");
        for(int i=0;i<list.size();++i) {
            var row=list.getCompoundOrEmpty(i);
            var id=row.read("id", UUIDUtil.CODEC).orElse(null);
            if(id==null || store.books.containsKey(id)) continue;
            var entry=new Entry(row.contains("file")?new Shelf.Ref(row.getStringOr("file", ""),row.getStringOr("digest", ""),row.getIntOr("pages", 0)):null);
            if(entry.pdf==null){
                entry.signature=row.getStringOr("author", "");
                for(int j=0;j<12;j++)entry.leaves[j]=row.getStringOr("p"+j, "");
            }
            store.books.put(id,entry);
        }
        return store;
    }
}
