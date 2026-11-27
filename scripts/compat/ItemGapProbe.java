import com.threerings.projectx.item.config.ItemConfig;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

/**
 * One-off, read-only audit: which item configs our catalog defines that the installed client
 * cannot resolve. Not a startup check and not part of the build; run it against a client
 * install to refresh {@code content/_internal/provenance/legacy-items.properties}.
 *
 * <pre>
 * SK="$HOME/.local/share/Steam/steamapps/common/Spiral Knights"
 * CP="$(ls "$SK"/code/*.jar | tr '\n' ':')"
 * javac --release 25 -cp "$CP" -d /tmp/item-gap scripts/compat/NativeConfig.java scripts/compat/ItemGapProbe.java
 * java -cp "/tmp/item-gap:$CP" ItemGapProbe "$SK" .
 * </pre>
 */
public final class ItemGapProbe {
    private ItemGapProbe() {}

    public static void main(String[] args) throws Exception {
        Path game = Path.of(args[0]);
        Path root = Path.of(args.length > 1 ? args[1] : ".");
        var manager = NativeConfig.load(game);

        var bindings = Files.readString(root.resolve("content/_internal/item-bindings.json"));
        var configs = new TreeMap<String, String>();
        var pattern = Pattern.compile("\"(config)\"\\s*:\\s*\"([^\"]+)\"");
        var matcher = pattern.matcher(bindings);
        while (matcher.find()) configs.put(matcher.group(2), matcher.group(2));

        var missing = new TreeMap<String, String>();
        for (var config : configs.keySet()) {
            if (config.startsWith("Recipe/")) continue;
            if (manager.d(ItemConfig.class, config) == null) missing.put(config, config);
        }
        System.out.println("catalog configs=" + configs.size() + " unresolved=" + missing.size());
        for (var config : missing.keySet()) System.out.println("MISSING " + config);
    }
}
