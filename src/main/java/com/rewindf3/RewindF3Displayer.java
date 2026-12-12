package com.rewindf3;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.client.gui.components.debug.DebugCustomRenderer;
import net.minecraft.client.gui.components.debug.DebugFact;
import net.minecraft.client.gui.components.debug.DebugGroup;
import net.minecraft.client.gui.components.debug.DebugGroups;
import net.minecraft.client.gui.components.debug.DebugScreenDisplayer;
import net.minecraft.resources.Identifier;

public interface RewindF3Displayer {
    void addPriorityLine(String line);

    void addLine(String line);

    void addToGroup(Identifier group, Collection<String> lines);

    void addToGroup(Identifier group, String line);

    static RewindF3Displayer create(
            final List<String> leftLines,
            final List<String> rightLines,
            final Map<Identifier, Collection<String>> groups,
            final List<String> regularLines
    ) {
        return new RewindF3Displayer() {
            @Override
            public void addPriorityLine(final String line) {
                if (leftLines.size() > rightLines.size()) {
                    rightLines.add(line);
                } else {
                    leftLines.add(line);
                }
            }

            @Override
            public void addLine(final String line) {
                regularLines.add(line);
            }

            @Override
            public void addToGroup(final Identifier group, final Collection<String> lines) {
                groups.computeIfAbsent(group, k -> new ArrayList<>()).addAll(lines);
            }

            @Override
            public void addToGroup(final Identifier group, final String line) {
                groups.computeIfAbsent(group, k -> new ArrayList<>()).add(line);
            }
        };
    }

    static DebugScreenDisplayer createBridge(
            final RewindF3Displayer rewindDisplayer,
            final List<String> regularLines,
            final List<DebugCustomRenderer> extraCustomRenderers
    ) {
        return new DebugScreenDisplayer() {
            @Override
            public void addPriorityLine(final String line) {
                rewindDisplayer.addPriorityLine(line);
            }

            @Override
            public void addToGroup(final DebugGroup group, final Collection<String> lines) {
                if (group == DebugGroups.MISC) {
                    regularLines.addAll(lines);
                } else {
                    rewindDisplayer.addToGroup(groupToId(group), lines);
                }
            }

            @Override
            public void addToGroup(final DebugGroup group, final String line) {
                if (group == DebugGroups.MISC) {
                    regularLines.add(line);
                } else {
                    rewindDisplayer.addToGroup(groupToId(group), line);
                }
            }

            @Override
            public void addFactToGroup(final DebugGroup group, final String name, final Consumer<DebugFact> builder) {
                DebugFact fact = new DebugFact();
                builder.accept(fact);
                String line = name + ": " + fact.result().getString();
                if (group == DebugGroups.MISC) {
                    regularLines.add(line);
                } else {
                    rewindDisplayer.addToGroup(groupToId(group), line);
                }
            }

            @Override
            public void addToGroup(final DebugGroup group, final DebugCustomRenderer customRenderer) {
                extraCustomRenderers.add(customRenderer);
            }
        };
    }

    private static Identifier groupToId(final DebugGroup group) {
        String raw = group.title().getString().toLowerCase().replaceAll("[^a-z0-9_.-]+", "_");
        if (raw.isEmpty()) {
            raw = "group_" + System.identityHashCode(group);
        }
        return Identifier.withDefaultNamespace(raw);
    }
}
