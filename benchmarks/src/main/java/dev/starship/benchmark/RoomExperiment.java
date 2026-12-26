package dev.starship.benchmark;

import net.minecraft.server.level.ServerLevel;

/** One server tick at a time. A non-null result ends the independent client process. */
interface RoomExperiment {
    String step(ServerLevel level, Chamber chamber);
}
