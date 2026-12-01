package org.owcord.runtime;

import dev.oreo.Json;
import dev.oreo.RuntimeExtension;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

public final class ChristmasConfig implements RuntimeExtension {
    record Reward(String name, int chance) {}
    record Config(int year, String zone, List<Reward> defaults,
                  Map<Integer, List<Reward>> days) {
        String start() { return LocalDate.of(year, 12, 1).toString(); }
        String end() { return LocalDate.of(year, 12, 24).toString(); }
        String campaign() { return "christmas-" + year; }
        List<Reward> pool(int day) {
            if (day < 1 || day > 24) throw new IllegalArgumentException("Invalid day");
            return days.getOrDefault(day, defaults);
        }
    }
    private Config config;
    private final SecureRandom random = new SecureRandom();

    @Override public boolean supports(String op) {
        return op.equals("owcord.christmas.config") || op.equals("owcord.christmas.roll");
    }
    private Config config() {
        if (config == null) {
            Path path = Path.of(System.getenv().getOrDefault("OWCORD_CHRISTMAS_CONFIG",
                "examples/christmas_bot/rewards.yml"));
            try {
                if (Files.size(path) > 65536) throw new IllegalArgumentException("Config too large");
                config = parse(Files.readString(path));
            } catch (IOException e) {
                throw new IllegalStateException("Cannot read Christmas YAML configuration", e);
            }
        }
        return config;
    }
    @Override public synchronized Object invoke(String op, List<Object> args) {
        if (!supports(op)) throw new IllegalArgumentException("Unknown Christmas operation");
        if (op.equals("owcord.christmas.config") && args.isEmpty()) {
            Config c = config();
            return Json.write(Map.of("year", c.year(), "zone", c.zone(), "campaign",
                c.campaign(), "start_date", c.start(), "end_date", c.end()));
        }
        if (op.equals("owcord.christmas.roll") && args.size() == 1
                && args.get(0) instanceof Number n && n.doubleValue() == n.intValue()) {
            return choose(config().pool(n.intValue()), random.nextInt(100));
        }
        throw new IllegalArgumentException("Invalid Christmas operation arguments");
    }
    static Config parse(String source) {
        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        options.setMaxAliasesForCollections(0);
        options.setCodePointLimit(65536);
        Map<?, ?> root = map(new Yaml(new SafeConstructor(options)).load(source));
        requireKeys(root, Set.of("year", "timezone", "default-rewards", "days"));
        int year = integer(root.get("year"));
        if (year < 2026 || year > 9999) throw new IllegalArgumentException("Invalid event year");
        String zone = string(root.get("timezone"));
        ZoneId.of(zone);
        List<Reward> defaults = pool(root.get("default-rewards"));
        Map<Integer, List<Reward>> days = new HashMap<>();
        if (root.containsKey("days")) {
            for (var entry : map(root.get("days")).entrySet()) {
                int day = integer(entry.getKey());
                if (day < 1 || day > 24) throw new IllegalArgumentException("Invalid override day");
                days.put(day, pool(entry.getValue()));
            }
        }
        return new Config(year, zone, defaults, Map.copyOf(days));
    }
    static String choose(List<Reward> pool, int ticket) {
        if (ticket < 0 || ticket >= 100) throw new IllegalArgumentException("Invalid ticket");
        for (Reward reward : pool) {
            if (ticket < reward.chance()) return reward.name();
            ticket -= reward.chance();
        }
        throw new IllegalStateException("Invalid reward pool");
    }
    private static List<Reward> pool(Object value) {
        if (!(value instanceof List<?> list) || list.isEmpty() || list.size() > 100)
            throw new IllegalArgumentException("Expected 1 to 100 rewards");
        List<Reward> result = new ArrayList<>();
        Set<String> names = new HashSet<>();
        int total = 0;
        for (Object item : list) {
            Map<?, ?> row = map(item);
            requireKeys(row, Set.of("name", "chance"));
            String name = string(row.get("name"));
            int chance = integer(row.get("chance"));
            if (name.length() > 60 || name.chars().anyMatch(Character::isISOControl)
                    || !names.add(name) || chance < 1 || chance > 100)
                throw new IllegalArgumentException("Invalid or duplicate reward");
            total += chance;
            result.add(new Reward(name, chance));
        }
        if (total != 100) throw new IllegalArgumentException("Reward chances must total 100");
        return List.copyOf(result);
    }
    private static Map<?, ?> map(Object o) {
        if (!(o instanceof Map<?, ?> m)) throw new IllegalArgumentException("Expected YAML mapping");
        return m;
    }
    private static String string(Object o) {
        if (!(o instanceof String s) || s.isBlank()) throw new IllegalArgumentException("Expected text");
        return s;
    }
    private static int integer(Object o) {
        if (!(o instanceof Integer i)) throw new IllegalArgumentException("Expected integer");
        return i;
    }
    private static void requireKeys(Map<?, ?> m, Set<String> allowed) {
        if (!allowed.containsAll(m.keySet())) throw new IllegalArgumentException("Unknown YAML key");
    }
}
