import com.threerings.config.*;
import com.threerings.projectx.craft.config.*;
import com.threerings.projectx.mission.config.MissionConfig;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Read-only stock oracle: resolves every native choose-exchange recipe into the exact ordered
 *  candidate list the client will draw from, so the server can reproduce the daily list. */
public final class MissionRecipeExport {
    public static void main(String[] args) throws Exception {
        boolean check = args.length == 3 && args[1].equals("--check");
        if (check ? args.length != 3 : args.length != 2)
            throw new IllegalArgumentException("Usage: MissionRecipeExport game-directory fresh-output-directory | "
                    + "MissionRecipeExport game-directory --check existing-file");
        Path game = Path.of(args[0]).toRealPath();
        Path target = Path.of(args[check ? 2 : 1]).toAbsolutePath().normalize();
        if (!check) {
            Path ancestor = target;
            while (!Files.exists(ancestor)) ancestor = ancestor.getParent();
            if (ancestor.toRealPath().startsWith(game) || Files.exists(target))
                throw new IOException("Choose a fresh output directory outside the installation");
        }
        var manager = NativeConfig.load(game);
        var missions = new TreeMap<String, Map<String, Object>>();
        for (MissionConfig config : manager.be(MissionConfig.class).kT()) {
            if (!(config.requirement instanceof MissionConfig.RandomChooseExchange exchange)) continue;
            var record = new LinkedHashMap<String, Object>();
            record.put("base", ingredients(exchange.ingredients));
            var choices = new ArrayList<Map<String, Object>>();
            for (var choice : exchange.choose) {
                var row = new LinkedHashMap<String, Object>();
                row.put("rarity", choice.rarity);
                row.put("choose", choice.choose);
                var refs = new ArrayList<Map<String, Object>>();
                var candidates = new ArrayList<Object>();
                for (var reference : choice.recipes) {
                    RecipeConfig recipe = manager.a(RecipeConfig.class, reference.ref);
                    if (recipe == null) throw new IllegalStateException(config.id + ": missing " + reference.ref);
                    var arguments = new TreeMap<String, String>();
                    for (var argument : reference.ref.lh().entrySet())
                        arguments.put(argument.getKey(), String.valueOf(argument.getValue()));
                    var ref = new LinkedHashMap<String, Object>();
                    ref.put("name", reference.ref.getName());
                    ref.put("arguments", arguments);
                    refs.add(ref);
                    for (IngredientConfig ingredient : recipe.i(manager)) {
                        if (choice.rarity != -1 && !ingredient.a(manager, choice.rarity)) continue;
                        candidates.add(ingredient(ingredient, config.id + " " + reference.ref.getName()));
                    }
                }
                row.put("recipes", refs);
                row.put("candidates", candidates);
                choices.add(row);
            }
            record.put("choices", choices);
            if (missions.put(config.id, record) != null)
                throw new IllegalStateException("Duplicate mission id " + config.id);
        }
        String text = json(missions) + "\n";
        if (check) {
            if (!Files.exists(target)) throw new IOException("Missing " + target);
            if (!Files.readString(target).equals(text))
                throw new AssertionError(target + " does not match the installed client; regenerate it");
            System.out.println("PASS: " + missions.size() + " choose-exchange missions match the installed client");
            return;
        }
        Files.createDirectories(target);
        Files.writeString(target.resolve("mission-recipes.json"), text);
        System.out.println("Exported " + missions.size() + " choose-exchange missions to "
                + target.resolve("mission-recipes.json"));
    }

    private static List<Object> ingredients(IngredientConfig[] ingredients) {
        var rows = new ArrayList<Object>();
        if (ingredients != null) for (var ingredient : ingredients) rows.add(ingredient(ingredient, "base"));
        return rows;
    }

    private static Map<String, Object> ingredient(IngredientConfig ingredient, String where) {
        if (!(ingredient instanceof IngredientConfig.Item item) || item.item == null)
            throw new IllegalStateException(
                    where + ": unsupported ingredient " + ingredient.getClass().getSimpleName());
        var row = new LinkedHashMap<String, Object>();
        row.put("item", item.item.getName());
        row.put("count", ingredient.count);
        return row;
    }

    private static String json(Object value) {
        if (value == null) return "null";
        if (value instanceof Boolean || value instanceof Integer) return String.valueOf(value);
        if (value instanceof String text)
            return '"' + text.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
        if (value instanceof Map<?, ?> map) {
            var parts = new ArrayList<String>();
            for (var entry : map.entrySet()) parts.add(json(entry.getKey()) + ":" + json(entry.getValue()));
            return "{" + String.join(",", parts) + "}";
        }
        if (value instanceof Iterable<?> list) {
            var parts = new ArrayList<String>();
            for (var element : list) parts.add(json(element));
            return "[" + String.join(",", parts) + "]";
        }
        throw new IllegalArgumentException("Unsupported JSON value: " + value.getClass());
    }
}
