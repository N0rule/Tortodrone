package org.tortodrone.core.world;

import java.util.List;
import org.tortodrone.core.character.StarterCatalog;

/** A native cosmetic scene effect emitted by verified stock actions. */
public record SceneEffect(
        long sequence,
        StarterCatalog.Model config,
        int timestamp,
        float x,
        float y,
        float rotation,
        int ownerOid,
        int targetActor,
        Integer targetEntry,
        Chat chat) {
    /**
     * A native {@code ActorChatEffect} payload: the balloon the stock client draws over one actor.
     *
     * <p>The client marshals {@code _bundle}, {@code _speaker}, {@code _message} and the
     * {@code ProjectXActorSpriteConfig$BalloonStyle} ordinal after the base effect fields, and
     * translates each string through its message bundle ({@code Q.g(_bundle, key)}). An empty
     * speaker means the bubble carries no name line; {@code getMessage()} still renders.
     */
    public record Chat(String bundle, String speaker, String message, int style) {
        /** {@code ProjectXActorSpriteConfig$BalloonStyle} ordinal order in the installed client. */
        public static final List<String> STYLES = List.of("HELP", "TALK", "SHOUT", "EMOTE", "THINK");

        public Chat {
            if (bundle == null || bundle.isBlank() || bundle.length() > 256)
                throw new IllegalArgumentException("Invalid chat bundle");
            if (speaker == null) speaker = "";
            if (speaker.length() > 256) throw new IllegalArgumentException("Invalid chat speaker");
            if (message == null || message.isBlank() || message.length() > 1024)
                throw new IllegalArgumentException("Invalid chat message");
            if (style < 0 || style >= STYLES.size()) throw new IllegalArgumentException("Invalid chat style");
        }

        /** The native balloon style ordinal for one client enum name, or -1 when unknown. */
        public static int style(String name) {
            return name == null ? -1 : STYLES.indexOf(name);
        }
    }

    public SceneEffect(
            long sequence,
            StarterCatalog.Model config,
            int timestamp,
            float x,
            float y,
            float rotation,
            int ownerOid,
            int targetActor,
            Integer targetEntry) {
        this(sequence, config, timestamp, x, y, rotation, ownerOid, targetActor, targetEntry, null);
    }

    public SceneEffect(
            long sequence,
            StarterCatalog.Model config,
            int timestamp,
            float x,
            float y,
            float rotation,
            int ownerOid,
            int targetActor) {
        this(sequence, config, timestamp, x, y, rotation, ownerOid, targetActor, null, null);
    }

    public SceneEffect(
            long sequence, StarterCatalog.Model config, int timestamp, float x, float y, float rotation, int ownerOid) {
        this(sequence, config, timestamp, x, y, rotation, ownerOid, 0, null, null);
    }

    public SceneEffect {
        if (targetEntry != null && (targetEntry < 1 || targetActor != 0))
            throw new IllegalArgumentException("Invalid effect entry identity");
        // A chat is always aimed at the entity that speaks it.
        if (chat != null && targetEntry == null && targetActor <= 0)
            throw new IllegalArgumentException("Actor chat needs a speaking target");
    }
}
