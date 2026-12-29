package wenjian;

import com.google.gson.JsonParser;
import java.io.*;
import java.nio.charset.StandardCharsets;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class ReadingTitleTest {
    @BeforeAll static void bootstrap(){
        if(net.neoforged.fml.loading.LoadingModList.get()==null)
            net.neoforged.fml.loading.LoadingModList.of(java.util.List.of(),java.util.List.of(),java.util.List.of(),java.util.List.of(),java.util.Map.of());
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }
    private final Language previous=Language.getInstance();
    @AfterEach void restoreLanguage(){Language.inject(previous);}

    private void language(String locale)throws IOException{
        var path="/assets/wenjian/lang/"+locale+".json";
        try(var in=new InputStreamReader(getClass().getResourceAsStream(path),StandardCharsets.UTF_8)){
            var entries=JsonParser.parseReader(in).getAsJsonObject();
            entries.addProperty("item.minecraft.book",locale.equals("zh_cn")?"书":"Book");
            Language.inject(new Language(){
                public String getOrDefault(String key,String fallback){return has(key)?entries.get(key).getAsString():fallback;}
                public boolean has(String key){return entries.has(key);}
                public boolean isDefaultRightToLeft(){return false;}
                public FormattedCharSequence getVisualOrder(FormattedText text){throw new UnsupportedOperationException();}
            });
        }
    }
    @Test void dedicatedServerCaptionsLocalizeBeforeEnteringMemories()throws Exception{
        language("zh_cn");
        assertEquals("文件簿",ReadingMark.title("item.wenjian.binder",0));
        assertEquals("现代装订书",ReadingMark.title("item.wenjian.modern_book",0));
        assertEquals("袖珍手记",ReadingMark.title("item.wenjian.pocket_journal · TesterB",2));
        assertEquals("竹简",ReadingMark.title("item.wenjian.bamboo_scroll",0));
        assertEquals("书",ReadingMark.title("item.minecraft.book",0));
        language("en_us");
        assertEquals("File Binder",ReadingMark.title("item.wenjian.binder",0));
        assertEquals("Modern Hardcover",ReadingMark.title("item.wenjian.modern_book",0));
        assertEquals("Pocket Journal",ReadingMark.title("item.wenjian.pocket_journal · TesterB",2));
        assertEquals("Bamboo Scroll",ReadingMark.title("item.wenjian.bamboo_scroll",0));
        assertEquals("Book",ReadingMark.title("item.minecraft.book",0));
    }

    @Test void openingNeverUsesTheHostFilenameAndPreservesCustomCoverNames()throws Exception{
        language("zh_cn");
        var id=java.util.UUID.randomUUID();
        var item=new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BOOK);
        var entry=new Archive.Entry(new wenjian.reader.Shelf.Ref("private-original.pdf","digest",2));
        var held=ReadingDesk.opening(id,1,id,item,entry,true);
        var placed=ReadingDesk.opening(id,1,id,item,entry,false);
        assertEquals("item.minecraft.book",held.text());
        assertEquals("书",ReadingMark.caption(placed).display());
        assertArrayEquals(held.data(),placed.data());
        item.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.literal("item.wenjian.binder"));
        var named=ReadingDesk.opening(id,1,id,item,entry,true);
        assertEquals("item.wenjian.binder",ReadingMark.caption(named).display());
        assertArrayEquals(held.data(),named.data());
        var draft=new Archive.Entry(null);
        assertNull(ReadingMark.read(ReadingDesk.opening(id,1,id,item,draft,true).data()));
        draft.signature="TesterB";
        var signed=ReadingDesk.opening(id,1,id,item,draft,false);
        assertEquals("item.wenjian.binder · TesterB",ReadingMark.caption(signed).display());
        assertEquals("item.wenjian.binder",ReadingMark.caption(signed).name());
    }

    @Test void openingKeepsLocalizedCaptionAndSignatureSeparateOnTheWire()throws Exception{
        language("zh_cn");
        var id=java.util.UUID.randomUUID();
        var mark=ReadingMark.forBook(id,false);
        for(long revision:new long[]{0,ReadingMark.LITERAL_COVER}){
            var open=new Wire.Output(id,revision,Wire.OPEN,1,2,12,"item.wenjian.pocket_journal · TesterB",mark);
            var buf=new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(),net.minecraft.core.RegistryAccess.EMPTY);
            try{
                Wire.Output.CODEC.encode(buf,open);
                var decoded=Wire.Output.CODEC.decode(buf);
                var caption=ReadingMark.caption(decoded);
                String expected=revision==0?"袖珍手记":"item.wenjian.pocket_journal";
                assertEquals(expected+" · TesterB",caption.display());
                assertEquals(expected,caption.name());
                assertEquals(ReadingMark.read(mark),ReadingMark.read(decoded.data()));
                assertFalse(buf.isReadable());
            }finally{buf.release();}
        }
        var literal=new Wire.Output(id,ReadingMark.LITERAL_COVER,Wire.OPEN,1,2,12,"夜班 · 第一册 · TesterB",mark);
        assertEquals("夜班 · 第一册",ReadingMark.caption(literal).name());
        assertEquals("夜班 · 第一册 · TesterB",ReadingMark.caption(literal).display());
        assertEquals("item.wenjian.binder 备份",ReadingMark.title("item.wenjian.binder 备份",0));
    }
}
