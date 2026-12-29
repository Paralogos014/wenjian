package wenjian;

import java.util.UUID;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import net.minecraft.locale.Language;

/** Domain-separated journal references cannot be submitted as book handles or card credentials. */
public final class ReadingMark {
    private ReadingMark(){}
    static UUID reference(String kind, String source){
        return UUID.nameUUIDFromBytes(("wenjian/journal/v1/"+kind+"/"+source).getBytes(StandardCharsets.UTF_8));
    }
    static byte[] forBook(UUID copy, boolean writable) {
        if(writable || copy==null)return new byte[0];
        UUID id=reference("book",copy.toString());
        return ByteBuffer.allocate(16).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).array();
    }
    // OPEN precedes all page requests. Its revision used to be zero, including
    // when an older dedicated server sent a raw item key. Page revisions are unchanged.
    static final long LITERAL_COVER=-1L;
    public record Caption(String name,String byline){
        public String display(){return name+byline;}
    }
    public static Caption caption(Wire.Output open){
        if(open.op()!=Wire.OPEN)throw new IllegalArgumentException("Expected OPEN");
        return resolve(open.text(),open.offset(),open.revision()==LITERAL_COVER);
    }
    private static Caption resolve(String text,int mode,boolean literal){
        int suffix=mode==2?text.lastIndexOf(" · "):-1;
        String name=suffix<0?text:text.substring(0,suffix);
        // Never interpret arbitrary player input or document contents as language keys.
        if(!literal)name=switch(name){
            case "item.wenjian.binder","item.wenjian.modern_book","item.minecraft.book",
                 "item.wenjian.pocket_journal","item.wenjian.bamboo_scroll" -> Language.getInstance().getOrDefault(name);
            default -> name;
        };
        return new Caption(name,suffix<0?"":text.substring(suffix));
    }
    public static String title(String caption,int mode){return resolve(caption,mode,false).name();}
    public static UUID read(byte[] bytes){
        if(bytes.length!=16)return null;
        var buf=ByteBuffer.wrap(bytes);
        return new UUID(buf.getLong(),buf.getLong());
    }
}
