package org.tortodrone.server;

import java.io.IOException;
import java.util.Comparator;
import java.util.Locale;
import org.tortodrone.core.world.MonsterCatalog;
import org.tortodrone.core.world.MonsterType;

/**
 * Read-only console listing for the deployed monster catalogue.
 *
 * <p>The stock F3 Actor Spawner lists every client actor config, including ones this server
 * cannot simulate. This command shows which catalogue type ids are actually spawnable and why
 * the others are refused, so an operator can pick a type instead of guessing config names.
 */
public final class MonsterCommands {
    private static final int PAGE_SIZE = 10;

    private MonsterCommands() {}

    public static String execute(String line, MonsterCatalog catalog) throws IOException {
        var words = line.strip().split("\\s+");
        if (words.length == 0 || !words[0].equalsIgnoreCase("monsters")) throw usage();
        int page = 1;
        var filter = new StringBuilder();
        for (int i = 1; i < words.length; i++) {
            if (words[i].equals("--page")) {
                if (i + 2 != words.length) throw new IOException("Page must be a positive integer");
                try {
                    page = Integer.parseInt(words[i + 1]);
                } catch (NumberFormatException invalid) {
                    throw new IOException("Page must be a positive integer");
                }
                if (page < 1) throw new IOException("Page must be a positive integer");
                break;
            }
            if (filter.length() > 0) filter.append(' ');
            filter.append(words[i]);
        }
        String query = filter.toString().toLowerCase(Locale.ROOT);
        var types = catalog.types().values().stream()
                .filter(type -> matches(type, query))
                .sorted(Comparator.comparing(MonsterType::id))
                .toList();
        int pages = Math.max(1, (types.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        if (page > pages) page = pages;
        int from = (page - 1) * PAGE_SIZE, to = Math.min(types.size(), from + PAGE_SIZE);
        var result = new StringBuilder("Type | Status | Display | Family | Native config");
        for (var type : types.subList(from, to)) {
            result.append('\n')
                    .append(type.id())
                    .append(" | ")
                    .append(type.supported() ? "spawnable" : "refused: " + String.join(", ", type.unsupported()))
                    .append(" | ")
                    .append(type.display())
                    .append(" | ")
                    .append(type.family())
                    .append(" | ")
                    .append(type.config());
        }
        result.append("\nMonster types: ")
                .append(types.size())
                .append(" | page ")
                .append(page)
                .append('/')
                .append(pages);
        return result.toString();
    }

    private static boolean matches(MonsterType type, String query) {
        if (query.isEmpty()) return true;
        return type.id().contains(query)
                || type.display().toLowerCase(Locale.ROOT).contains(query)
                || type.family().toLowerCase(Locale.ROOT).contains(query)
                || type.config().toLowerCase(Locale.ROOT).contains(query);
    }

    private static IOException usage() {
        return new IOException("Usage: monsters [filter] [--page N]");
    }
}
