package packaging;

import java.util.List;
import java.util.Set;
import java.nio.file.Path;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.BusBuilder;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.fml.startup.StartupArgs;

/** Run each physical artifact in a separate JVM without main class directories on its class path. */
public final class SideCheck {
    private static void check(boolean ok,String what){
        if(!ok)throw new AssertionError(what);
    }
    public static void main(String[] args)throws Exception {
        boolean client=args[0].equals("client");
        boolean legacy=Boolean.parseBoolean(args[1]);
        var dist=client?Dist.CLIENT:Dist.DEDICATED_SERVER;
        var startup = new StartupArgs(Path.of(""),true,dist,false,new String[0],Set.of(),List.of(),
                Thread.currentThread().getContextClassLoader());
        try(var loader = FMLLoader.create(startup)) {
            var game = loader.getCurrentClassLoader();
            Thread.currentThread().setContextClassLoader(game);
            verify(game,args,client,legacy,dist);
        }
    }
    private static void verify(ClassLoader game,String[] args,boolean client,boolean legacy,Dist dist) throws Exception {
        game.loadClass("net.minecraft.SharedConstants").getMethod("tryDetectVersion").invoke(null);
        game.loadClass("net.minecraft.server.Bootstrap").getMethod("bootStrap").invoke(null);
        var mod=game.loadClass("wenjian.Wenjian");
        var source=mod.getProtectionDomain().getCodeSource().getLocation().getPath();
        check(source.contains("-"+args[0]+".jar"),source);
        var protocol = mod.getDeclaredField("PROTOCOL");
        protocol.setAccessible(true);
        check(protocol.get(null).equals(legacy?"5-activity":"5"),"Wrong protocol");
        for(var api:List.of("gru/FieldNotebook","gru/Statements","gru/StatementLedger"))
            check(mod.getResource(api+".class")!=null,api);
        for(var ui:List.of("client/FieldPages","ClientInstall","gru/DeskClient"))
            check((mod.getResource(ui+".class")!=null)==client,ui);
        for(var item:List.of("field_notebook","statement")){
            check(mod.getResource("/data/wenjian/recipe/"+item+".json")!=null,item+" recipe");
            for(var folder:List.of("items","models/item"))
                check((mod.getResource("/assets/wenjian/"+folder+"/"+item+".json")!=null)==client,item+" model");
        }
        var bus=BusBuilder.builder().build();
        var constructor=mod.getConstructor(IEventBus.class, Dist.class);
        try{
            constructor.newInstance(bus,client?Dist.DEDICATED_SERVER:Dist.CLIENT);
            throw new AssertionError("Accepted the wrong side");
        }catch(java.lang.reflect.InvocationTargetException expected){
            check(expected.getCause() instanceof IllegalStateException && expected.getCause().getMessage().contains("client / server"),"Unexpected failure");
        }
        constructor.newInstance(bus,dist);
        if(client)game.loadClass("wenjian.ClientInstall").getConstructor(IEventBus.class).newInstance(bus);
        bus.post((Event)game.loadClass("net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent").getConstructor().newInstance());
        System.out.println("Wenjian entry and payload registration passed: "+args[0]+" / "+protocol.get(null));
    }
}
