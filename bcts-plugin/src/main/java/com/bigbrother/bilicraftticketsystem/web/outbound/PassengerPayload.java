package com.bigbrother.bilicraftticketsystem.web.outbound;

import com.bergerkiller.bukkit.tc.controller.MinecartGroup;
import com.bergerkiller.bukkit.tc.controller.MinecartMember;
import com.bigbrother.bilicraftticketsystem.web.Envelope;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.bukkit.entity.Player;

final class PassengerPayload {
    private PassengerPayload() {
    }

    static ArrayNode collect(MinecartGroup group) {
        ArrayNode passengers = Envelope.MAPPER.createArrayNode();
        for (MinecartMember<?> member : group) {
            var entity = member.getEntity();
            if (entity == null) {
                continue;
            }
            for (Player player : entity.getPlayerPassengers()) {
                write(passengers.addObject(), player);
            }
        }
        return passengers;
    }

    static void write(ObjectNode payload, Player player) {
        payload.put("uuid", player.getUniqueId().toString());
        payload.put("name", player.getName());
    }
}
