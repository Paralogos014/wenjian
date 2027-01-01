package wenjian;

import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.BusBuilder;
import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Run each physical artifact in a separate JVM without main class directories on its class path. */
public final class SideCheck {
    private static void check(boolean ok,String what){
        if(!ok)throw new AssertionError(what);
    }
    public static void main(String[] args)throws Exception {
        boolean client=args[0].equals("client");
        boolean legacy=Boolean.parseBoolean(args[1]);
        LoadingModList.of(List.of(),List.of(),List.of(),List.of(),Map.of());
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var dist=client?Dist.CLIENT:Dist.DEDICATED_SERVER;
        var source=Wenjian.class.getProtectionDomain().getCodeSource().getLocation().getPath();
        check(source.endsWith("-"+args[0]+".jar"),source);
        check(Wenjian.LEGACY==legacy,"Unexpected activity profile");
        check(Wenjian.PROTOCOL.equals(legacy?"5-activity":"5"),"Wrong protocol");
        check(Wenjian.class.getResource("gru/FieldNotebook.class")!=null,"Notebook item and server API");
        check((Wenjian.class.getResource("client/FieldPages.class")!=null)==client,"Notebook reader");
        check((Wenjian.class.getResource("/assets/wenjian/models/item/field_notebook.json")!=null)==client,"Notebook model");
        check(Wenjian.class.getResource("/data/wenjian/recipe/field_notebook.json")!=null,"Notebook recipe");
        check(Wenjian.class.getResource("gru/Statements.class")!=null,"Statement item and server API");
        check(Wenjian.class.getResource("gru/StatementLedger.class")!=null,"Statement ledger");
        check((Wenjian.class.getResource("/assets/wenjian/models/item/statement.json")!=null)==client,"Statement model");
        check(Wenjian.class.getResource("/data/wenjian/recipe/statement.json")!=null,"Statement recipe");
        check((Wenjian.class.getResource("ClientInstall.class")!=null)==client,"Client entry point");
        check((Wenjian.class.getResource("gru/DeskClient.class")!=null)==client,"Client UI");
        check((Wenjian.class.getResource("/assets/wenjian/models/item/notice.json")!=null)==client,"Item models");
        var bus=BusBuilder.builder().build();
        int items=BuiltInRegistries.ITEM.size(),blocks=BuiltInRegistries.BLOCK.size();
        try{
            new Wenjian(bus,client?Dist.DEDICATED_SERVER:Dist.CLIENT);
            throw new AssertionError("Accepted the wrong side");
        }catch(IllegalStateException expected){check(expected.getMessage().contains("client / server"),"Unexpected failure");}
        new Wenjian(bus,dist);
        if(client)new ClientInstall(bus);
        bus.post(new RegisterPayloadHandlersEvent());
        check(BuiltInRegistries.ITEM.size()==items&&BuiltInRegistries.BLOCK.size()==blocks,"Unexpected registrations");
        System.out.println("Wenjian entry and payload registration passed: "+args[0]+" / "+Wenjian.PROTOCOL);
    }
}
