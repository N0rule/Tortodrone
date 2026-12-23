package org.tortodrone.resources;

import static org.tortodrone.support.TestWire.check;

import java.nio.file.Path;

/** Stock town destinations resolve through content/shared/destinations.yml, not Java literals. */
public final class DestinationCatalogTest {
    private DestinationCatalogTest() {}

    public static void main(String[] args) throws Exception {
        var catalog = ContentManager.load(Path.of(".")).scenes();
        check(
                catalog.destination("training").name().equals("%dungeon:m.advanced_training"),
                "training opens the deployed training hall");
        check(
                catalog.destination("lab").name().equals("%dungeon:m.haven_laboratory"),
                "lab opens the deployed laboratory");
        check(
                catalog.destination("hoh").name().equals("%dungeon:m.hall_of_heroes_star4"),
                "hoh opens the deployed hall of heroes");
        check(
                catalog.destination("haven_arcade").name().equals("%town:m.haven_arcade")
                        && catalog.destination("haven_bazaar").name().equals("%town:m.haven_bazaar")
                        && catalog.destination("haven_eastside").name().equals("%town:m.haven_eastside"),
                "stock town-title tokens resolve to their towns");
        check(catalog.destination("no_such_destination") == null, "unmapped and unmatched tokens stay unresolved");
    }
}
