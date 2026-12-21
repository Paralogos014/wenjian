package wenjian;

import java.util.UUID;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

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
    public static String title(String caption, int mode){
        int suffix=mode==2?caption.lastIndexOf(" · "):-1;
        return suffix<0?caption:caption.substring(0,suffix);
    }
    public static UUID read(byte[] bytes){
        if(bytes.length!=16)return null;
        var buf=ByteBuffer.wrap(bytes);
        return new UUID(buf.getLong(),buf.getLong());
    }
}
