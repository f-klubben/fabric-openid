package dk.fklub.fabricopenid.tags;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

public final class TagSync {
    private TagSync() {
    }

    public record Plan(Set<String> add, Set<String> remove) {
    }

    public static Plan plan(Collection<String> currentTags, Collection<String> groups, String prefix) {
        Set<String> desired = new LinkedHashSet<>();
        for (String group : groups) {
            String tag = tag(group, prefix);
            if (tag != null) {
                desired.add(tag);
            }
        }
        Set<String> remove = new LinkedHashSet<>();
        for (String tag : currentTags) {
            if (tag.startsWith(prefix) && !desired.contains(tag)) {
                remove.add(tag);
            }
        }
        Set<String> add = new LinkedHashSet<>(desired);
        add.removeAll(currentTags);
        return new Plan(add, remove);
    }

    static String tag(String group, String prefix) {
        String normalized = group.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]+", "-");
        normalized = normalized.replaceAll("^-+|-+$", "");
        return normalized.isEmpty() ? null : prefix + normalized;
    }
}
