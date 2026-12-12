package com.rewindf3;

import java.util.Collection;
import net.minecraft.resources.Identifier;

public interface RewindF3Displayer {
    void addPriorityLine(String line);

    void addLine(String line);

    void addToGroup(Identifier group, Collection<String> lines);

    void addToGroup(Identifier group, String line);
}
