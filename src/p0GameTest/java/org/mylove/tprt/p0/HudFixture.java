package org.mylove.tprt.p0;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.Direction;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import org.mylove.tprt.Tprt;
import org.mylove.tprt.perf.cache.TprtEntityStateCache;
import org.mylove.tprt.registries.item.ItemsRegistry;
import slimeknights.tconstruct.library.modifiers.ModifierId;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.CuriosCapability;
import top.theillusivec4.curios.api.event.CurioChangeEvent;
import top.theillusivec4.curios.api.type.capability.ICurio;
import top.theillusivec4.curios.api.type.capability.ICuriosItemHandler;
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

/** An isolated server player with actual Curios stacks and an in-memory Forge packet sink. */
final class HudFixture implements AutoCloseable {
    final FakePlayer player;
    final List<byte[]> packets = new ArrayList<>();
    private final ICurioStacksHandler slots;
    private final String identifier;

    HudFixture(ServerLevel level, int count) throws ReflectiveOperationException {
        this(level, count, UUID.randomUUID());
    }

    HudFixture(ServerLevel level, int count, UUID id) throws ReflectiveOperationException {
        this(level, count, id, "charm");
    }

    HudFixture(ServerLevel level, int count, UUID id, String identifier) throws ReflectiveOperationException {
        this.identifier = identifier;
        var profile = new GameProfile(id, "P4");
        player = count > 0 && Boolean.getBoolean("tprt.p0.minimal") && CuriosApi.getPlayerSlots(level).isEmpty()
                ? new SlotlessPackPlayer(level, profile) : new FakePlayer(level, profile);
        var connection = new Connection(PacketFlow.SERVERBOUND) {
            @Override public void send(Packet<?> packet) {
                if (packet instanceof ClientboundCustomPayloadPacket payload &&
                        payload.getIdentifier().equals(Tprt.getResource("main"))) {
                    var data = payload.getData();
                    try {
                        var bytes = new byte[data.readableBytes()];
                        data.readBytes(bytes);
                        packets.add(bytes);
                    } finally {
                        data.release();
                    }
                }
            }
        };
        player.connection = new ServerGamePacketListenerImpl(level.getServer(), connection, player);
        if (count == 0) {
            // Hand and packet tests use the pack's unmodified player, including absent capabilities.
            slots = null;
            return;
        }
        var inventory = CuriosApi.getCuriosInventory(player).resolve()
                .orElseThrow(() -> new IllegalStateException("Missing Curios inventory on HUD test player"));
        // Only the API is on the compile classpath. Use the runtime's real slot implementation
        // so the test works even when the current pack provides no player accessory slots.
        slots = (ICurioStacksHandler) Class.forName("top.theillusivec4.curios.common.inventory.CurioStacksHandler")
                .getConstructor(ICuriosItemHandler.class, String.class, int.class, boolean.class,
                        boolean.class, boolean.class, ICurio.DropRule.class)
                .newInstance(inventory, identifier, count, true, false, true, ICurio.DropRule.DEFAULT);
        var layout = new LinkedHashMap<String, ICurioStacksHandler>();
        layout.put(identifier, slots);
        inventory.setCurios(layout);
    }

    // Without any player slots Curios hides its inventory capability. Expose its real handler
    // only on this test player, leaving the minimal pack and all other entities unchanged.
    private static final class SlotlessPackPlayer extends FakePlayer {
        private final LazyOptional<ICuriosItemHandler> inventory;

        SlotlessPackPlayer(ServerLevel level, GameProfile profile) throws ReflectiveOperationException {
            super(level, profile);
            var handler = (ICuriosItemHandler) Class.forName(
                    "top.theillusivec4.curios.common.capability.CurioInventoryCapability$CurioInventoryWrapper")
                    .getConstructor(LivingEntity.class).newInstance(this);
            inventory = LazyOptional.of(() -> handler);
        }

        @Override public <T> LazyOptional<T> getCapability(Capability<T> capability, Direction side) {
            if (capability == CuriosCapability.INVENTORY && inventory != null) return inventory.cast();
            return super.getCapability(capability, side);
        }
    }

    static ItemStack item(String... ids) {
        var tool = LiveContracts.weapon(ItemsRegistry.anchor_sword.get());
        for (String id : ids) tool.addModifier(new ModifierId("tprt", id), 1);
        return tool.createStack();
    }

    CurioChangeEvent replace(int index, ItemStack next) {
        if (slots == null) throw new IllegalStateException("No test slots requested");
        var stacks = slots.getStacks();
        var previous = stacks.getStackInSlot(index);
        stacks.setStackInSlot(index, next);
        var event = new CurioChangeEvent(player, identifier, index, previous, next);
        TprtEntityStateCache.onCurioChange(event);
        return event;
    }

    @Override public void close() {
        MinecraftForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedOutEvent(player));
        TprtEntityStateCache.onEntityLeaveLevel(new EntityLeaveLevelEvent(player, player.level()));
    }
}
