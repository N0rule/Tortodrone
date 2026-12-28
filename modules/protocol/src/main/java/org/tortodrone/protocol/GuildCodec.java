package org.tortodrone.protocol;

import static org.tortodrone.protocol.SessionCodec.*;
import static org.tortodrone.protocol.WireWriter.*;

import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.tortodrone.core.WireTypes;
import org.tortodrone.core.character.ItemCatalog;

/** Guild-owned downstream frames; shares the connection symbol tables. */
public final class GuildCodec extends WireWriter {
    public GuildCodec(WireContext context, ItemCatalog catalog) {
        super(context, catalog);
    }

    public byte[] openHall(short message, List<org.tortodrone.core.guild.OpenHall> halls) throws IOException {
        return frame(out -> {
            objectHeader(out, message, "com.threerings.projectx.guild.data.OpenHallObject", OPEN_HALL_OID);
            type(out, WireTypes.DSET);
            out.writeInt(halls.size());
            for (var hall : halls) {
                type(out, "com.threerings.projectx.guild.data.OpenHallEntry");
                out.writeInt((int) hall.guildId());
                name(out, hall.name());
                out.writeInt(hall.population());
            }
        });
    }

    public byte[] guild(short message, org.tortodrone.core.guild.View view) throws IOException {
        return frame(out -> {
            objectHeader(
                    out,
                    message,
                    "com.threerings.projectx.guild.data.GuildObject",
                    guildOid(view.guild().id()));
            guildBody(out, view);
        });
    }

    private void guildBody(DataOutputStream out, org.tortodrone.core.guild.View view) throws IOException {
        var guild = view.guild();
        type(out, "com.threerings.projectx.guild.data.GuildPeerMarshaller");
        out.writeInt(guildOid(guild.id()));
        out.writeInt(GUILD_PEER_SERVICE);
        type(out, "com.threerings.crowd.chat.data.SpeakMarshaller");
        out.writeInt(guildOid(guild.id()));
        out.writeInt(GUILD_CHAT_SERVICE);
        out.writeInt((int) guild.id());
        name(out, guild.name());
        out.writeLong(guild.formed());
        type(out, WireTypes.DSET);
        out.writeInt(view.members().size());
        for (var member : view.members()) guildMember(out, member);
        out.writeInt(0);
        out.writeInt(0); // hallSceneId, designSceneId: no hall scene is authored yet
        string(out, guild.motd());
        out.writeBoolean(guild.hallOpen());
        out.writeInt(guild.energy());
        out.writeInt(guild.upkeepCost());
        out.writeLong(guild.upkeepTime());
        out.writeBoolean(guild.inDefault());
        emptyCollection(out); // attributes: the guild shop is not served
        out.writeInt(guild.memberLimit());
        emptyDSet(out); // guild chat history
    }

    private void guildMember(DataOutputStream out, org.tortodrone.core.guild.Member member) throws IOException {
        type(out, "com.threerings.projectx.guild.data.GuildMemberEntry");
        name(out, member.name());
        out.writeInt(member.worldId());
        type(out, "com.threerings.projectx.social.data.Whereabouts$Offline");
        out.writeLong(member.lastSession());
        out.writeByte(member.rank());
        out.writeInt(member.commandOrder());
        out.writeLong(member.joined());
    }

    public byte[] guildChanges(org.tortodrone.core.guild.View before, org.tortodrone.core.guild.View after)
            throws IOException {
        var events = new ArrayList<Writer>();
        int oid = guildOid(after.guild().id());
        var g0 = before.guild();
        var g1 = after.guild();
        if (!g0.name().equals(g1.name())) events.add(o -> attribute(o, oid, "name", v -> name(v, g1.name())));
        if (!g0.motd().equals(g1.motd())) events.add(o -> attribute(o, oid, "motd", v -> value(v, g1.motd())));
        if (g0.hallOpen() != g1.hallOpen())
            events.add(o -> attribute(o, oid, "hallOpen", v -> value(v, g1.hallOpen())));
        if (g0.energy() != g1.energy()) events.add(o -> attribute(o, oid, "energy", v -> value(v, g1.energy())));
        if (g0.upkeepCost() != g1.upkeepCost())
            events.add(o -> attribute(o, oid, "upkeepCost", v -> value(v, g1.upkeepCost())));
        if (g0.upkeepTime() != g1.upkeepTime())
            events.add(o -> attribute(o, oid, "upkeepTime", v -> value(v, g1.upkeepTime())));
        if (g0.inDefault() != g1.inDefault())
            events.add(o -> attribute(o, oid, "inDefault", v -> value(v, g1.inDefault())));
        var old = new java.util.HashMap<String, org.tortodrone.core.guild.Member>();
        for (var member : before.members()) old.put(member.name(), member);
        var current = new java.util.HashSet<String>();
        for (var member : after.members()) {
            current.add(member.name());
            var previous = old.get(member.name());
            if (previous == null
                    || previous.rank() != member.rank()
                    || previous.commandOrder() != member.commandOrder()
                    || previous.lastSession() != member.lastSession())
                events.add(o -> {
                    partyEntry(o, oid, "members", previous == null ? "EntryAddedEvent" : "EntryUpdatedEvent");
                    guildMember(o, member);
                });
        }
        for (var member : before.members())
            if (!current.contains(member.name()))
                events.add(o -> {
                    partyEntry(o, oid, "members", "EntryRemovedEvent");
                    name(o, member.name());
                });
        return frame(out -> {
            eventHeader(out, "CompoundEvent", oid);
            type(out, WireTypes.ARRAY_LIST);
            out.writeInt(events.size());
            for (var event : events) event.write(out);
        });
    }

    public byte[] guildCleared(int player) throws IOException {
        return frame(out -> {
            eventHeader(out, "CompoundEvent", player);
            type(out, WireTypes.ARRAY_LIST);
            out.writeInt(3);
            attribute(out, player, "guild", o -> name(o, null));
            attribute(out, player, "guildId", o -> value(o, 0));
            attribute(out, player, "guildOid", o -> value(o, 0));
        });
    }

    public byte[] expansionDialog(
            int player, long guildId, List<Integer> expansions, boolean inDefault, float prorate, long created)
            throws IOException {
        return frame(out -> {
            eventHeader(out, "CompoundEvent", player);
            type(out, WireTypes.ARRAY_LIST);
            out.writeInt(2);
            attribute(out, player, "sceneDialogCreated", o -> value(o, created));
            attribute(out, player, "sceneDialog", o -> {
                type(o, "com.threerings.projectx.guild.data.ExpansionDialogInfo");
                dialogBase(o);
                o.writeShort(0);
                o.writeShort(0); // model, animation
                string(o, null);
                string(o, null); // name, title
                o.writeInt((int) guildId);
                hallExpansions(o, expansions);
                o.writeBoolean(inDefault);
                o.writeFloat(prorate);
            });
        });
    }

    public byte[] hallGlobalDialog(
            int player, long guildId, int type, List<Integer> expansions, String current, long created)
            throws IOException {
        return frame(out -> {
            eventHeader(out, "CompoundEvent", player);
            type(out, WireTypes.ARRAY_LIST);
            out.writeInt(2);
            attribute(out, player, "sceneDialogCreated", o -> value(o, created));
            attribute(out, player, "sceneDialog", o -> {
                type(o, "com.threerings.projectx.guild.data.HallGlobalDialogInfo");
                dialogBase(o);
                o.writeShort(0);
                o.writeShort(0);
                string(o, null);
                string(o, null);
                o.writeInt((int) guildId);
                type(o, "com.threerings.projectx.guild.data.HallGlobalType");
                o.writeByte(type);
                hallExpansions(o, expansions);
                string(o, current == null ? "" : current);
            });
        });
    }

    private static void dialogBase(DataOutputStream out) throws IOException {
        out.writeShort(0);
        out.writeShort(0);
        out.writeFloat(0);
        out.writeShort(0);
        out.writeShort(0);
    }

    private void hallExpansions(DataOutputStream out, List<Integer> expansions) throws IOException {
        out.writeBoolean(true);
        out.writeInt(expansions.size());
        for (int expansion : expansions) {
            type(out, "com.threerings.projectx.guild.data.HallExpansion");
            out.writeByte(expansion);
        }
    }

    /** A guild record page: {@code entryCount} is the filter's total, not the page size. */
    public byte[] guildLog(short request, int oid, org.tortodrone.core.guild.Page page) throws IOException {
        return frame(out -> {
            eventHeader(out, "InvocationResponseEvent", oid);
            out.writeShort(request);
            out.writeByte(1);
            out.writeBoolean(true);
            out.writeInt(1);
            type(out, "com.threerings.projectx.guild.data.GuildLogPage");
            out.writeInt(page.entryCount());
            out.writeBoolean(true); // logEntries: non-null List<GuildLogEntry>
            out.writeInt(page.entries().size());
            for (var entry : page.entries()) {
                type(out, "com.threerings.projectx.guild.data.GuildLogEntry");
                out.writeLong(entry.id());
                type(out, "com.threerings.projectx.guild.data.GuildLogEntry$Type");
                out.writeByte(entry.type());
                string(out, entry.knightName());
                out.writeLong(entry.when());
                var args = entry.args();
                if (args == null || args.isEmpty()) out.writeShort(0);
                else {
                    type(out, "[Ljava.lang.String;");
                    out.writeInt(args.size());
                    out.writeShort((args.size() + 7) / 8);
                    for (int i = 0; i < args.size(); i += 8) {
                        int mask = 0;
                        for (int j = i; j < Math.min(i + 8, args.size()); j++) mask |= 1 << (j - i);
                        out.writeByte(mask);
                    }
                    for (String arg : args) out.writeUTF(arg);
                }
            }
        });
    }
}
