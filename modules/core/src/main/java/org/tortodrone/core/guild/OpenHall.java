package org.tortodrone.core.guild;

/** One open guild hall listed by the open-hall selection dialog. */
public record OpenHall(long guildId, String name, int population) {}
