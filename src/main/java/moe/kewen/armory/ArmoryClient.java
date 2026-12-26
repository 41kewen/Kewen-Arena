package moe.kewen.armory;

import com.mojang.blaze3d.platform.InputConstants;
import moe.kewen.protocol.ArenaNet;
import moe.kewen.protocol.Wire;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.*;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.lwjgl.glfw.GLFW;

@Mod("kewen_armory")
public final class ArmoryClient {
    public ArmoryClient(FMLJavaModLoadingContext context) {
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT,()->()->Client.install(context));
    }
    public static final class Client {
        private static final KeyMapping OPEN=new KeyMapping("key.kewen_armory.open",KeyConflictContext.IN_GAME,
                InputConstants.Type.KEYSYM,GLFW.GLFW_KEY_J,"key.categories.kewen_armory");
        private static final KeyMapping STATS=new KeyMapping("key.kewen_armory.board",KeyConflictContext.IN_GAME,
                InputConstants.Type.KEYSYM,GLFW.GLFW_KEY_U,"key.categories.kewen_armory");
        private Wire.Board board=Wire.Board.clear();
        private int remaining;
        private static void install(FMLJavaModLoadingContext context) {
            Client client=new Client();
            context.getModEventBus().addListener(client::keys);
            ArenaNet.register(null,client::receive);
            MinecraftForge.EVENT_BUS.register(client);
        }
        private void keys(RegisterKeyMappingsEvent event) { event.register(OPEN);event.register(STATS); }
        private void receive(Object message) {
            Minecraft mc=Minecraft.getInstance();
            if (mc.player==null || mc.getConnection()==null) return;
            if (message instanceof Wire.Board b) {
                if (b.phase()==Wire.LIVE && board.phase()!=Wire.LIVE) {
                    mc.player.sendSystemMessage(Component.literal("按 "+OPEN.getTranslatedKeyMessage().getString()
                            +" 配装，按住 "+STATS.getTranslatedKeyMessage().getString()+" 查看双方战绩。"));
                }
                board=b; remaining=b.phase()==Wire.RESULT?110:0;
            } else if (message instanceof Wire.Catalog catalog) {
                mc.setScreen(new LoadoutScreen(catalog));
            } else if (message instanceof Wire.Options options && mc.screen instanceof LoadoutScreen screen) {
                screen.options(options);
            } else if (message instanceof Wire.Reply reply) {
                if (mc.screen instanceof LoadoutScreen screen) screen.response(reply);
                if (reply.saved() || !(mc.screen instanceof LoadoutScreen))
                    mc.player.displayClientMessage(Component.literal(reply.info()),true);
            }
        }
        @SubscribeEvent public void tick(TickEvent.ClientTickEvent event) {
            if (event.phase!=TickEvent.Phase.END) return;
            if (remaining>0 && --remaining==0) board=Wire.Board.clear();
            Minecraft mc=Minecraft.getInstance();
            while (OPEN.consumeClick()) {
                if (mc.player==null || mc.getConnection()==null || mc.screen!=null) continue;
                if (ArenaNet.has(mc.getConnection().getConnection())) ArenaNet.request(Wire.Call.open());
                else mc.player.displayClientMessage(Component.literal("当前服务器未开启团队战备室"),true);
            }
            while (STATS.consumeClick()) { /* Only the held state is used. */ }
        }
        @SubscribeEvent public void disconnect(ClientPlayerNetworkEvent.LoggingOut event) {
            board=Wire.Board.clear();remaining=0;
        }
        @SubscribeEvent(priority=EventPriority.LOWEST) public void render(RenderGuiEvent.Post event) {
            if (board.phase()==Wire.CLEAR) return;
            Minecraft mc=Minecraft.getInstance();
            if (mc.player==null || mc.options.hideGui || mc.screen!=null) return;
            var local=board.player(mc.player.getUUID());
            if (local==null) return;
            ScoreHud.draw(event.getGuiGraphics(),mc.font,board,local,STATS.isDown(),STATS.getTranslatedKeyMessage().getString());
        }
        @SubscribeEvent public void name(RenderNameTagEvent event) {
            if (board.phase()!=Wire.LIVE || !(event.getEntity() instanceof Player player)) return;
            var entry=board.player(player.getUUID());
            if (entry==null) return;
            event.setContent(Component.literal(entry.red()?"[红] ":"[蓝] ").withStyle(entry.red()?ChatFormatting.RED:ChatFormatting.AQUA)
                    .append(event.getOriginalContent()));
        }
    }
}
