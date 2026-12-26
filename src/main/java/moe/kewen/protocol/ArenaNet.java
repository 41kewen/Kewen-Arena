package moe.kewen.protocol;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.Connection;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkHooks;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import java.util.function.*;
import static moe.kewen.protocol.Wire.*;

/** Shared protocol only. Each physical side supplies its own callbacks; neither jar links the other entry point. */
public final class ArenaNet {
    private ArenaNet() {}
    private static final String VERSION="2.0";
    private static final ResourceLocation NAME=ResourceLocation.parse("kewen_arena:match");
    private static final SimpleChannel CHANNEL=NetworkRegistry.newSimpleChannel(
            NAME,()->VERSION,
            NetworkRegistry.acceptMissingOr(VERSION),NetworkRegistry.acceptMissingOr(VERSION));
    public static void register(BiConsumer<ServerPlayer,Call> server,Consumer<Object> client) {
        CHANNEL.messageBuilder(Call.class,0,NetworkDirection.PLAY_TO_SERVER)
                .encoder(Call::write).decoder(Call::read)
                .consumerMainThread((message,ctx)->{
                    ServerPlayer player=ctx.get().getSender();
                    if (player!=null && server!=null) server.accept(player,message);
                }).add();
        CHANNEL.messageBuilder(Catalog.class,1,NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Catalog::write).decoder(Catalog::read)
                .consumerMainThread((message,ctx)->{ if (client!=null) client.accept(message); }).add();
        CHANNEL.messageBuilder(Options.class,2,NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Options::write).decoder(Options::read)
                .consumerMainThread((message,ctx)->{ if (client!=null) client.accept(message); }).add();
        CHANNEL.messageBuilder(Reply.class,3,NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Reply::write).decoder(Reply::read)
                .consumerMainThread((message,ctx)->{ if (client!=null) client.accept(message); }).add();
        CHANNEL.messageBuilder(Board.class,4,NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Board::write).decoder(Board::read)
                .consumerMainThread((message,ctx)->{ if (client!=null) client.accept(message); }).add();
    }
    // On Forge 47.4.20 isRemotePresent can also match a REGISTER echo from a client
    // that never installed the extension. Only trust the remote FML handshake here.
    private static boolean supports(Connection c,String remoteMod) {
        if (c==null || !c.isConnected()) return false;
        var remote=NetworkHooks.getConnectionData(c);
        return remote!=null && remote.getModData().containsKey(remoteMod)
                && VERSION.equals(remote.getChannels().get(NAME));
    }
    public static boolean has(Connection c) { return supports(c,"ffaserver"); }
    public static boolean has(ServerPlayer p) {
        return !(p instanceof FakePlayer) && p.connection!=null && supports(p.connection.connection,"kewen_armory");
    }
    public static void send(ServerPlayer player,Object packet) {
        if (has(player)) CHANNEL.send(PacketDistributor.PLAYER.with(()->player),packet);
    }
    public static void request(Call call) { CHANNEL.sendToServer(call); }
}
