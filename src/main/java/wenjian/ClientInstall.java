package wenjian;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;

@Mod(value="wenjian",dist=Dist.CLIENT)
public final class ClientInstall {
    public ClientInstall(IEventBus bus){
        Wire.display=wenjian.client.ReaderScreen::receive;
        CardWire.display=wenjian.client.CardScreen::receive;
        wenjian.client.ReaderScreen.install();
        wenjian.client.CardScreen.install(bus);
        wenjian.gru.DeskClient.install(bus);
    }
}
