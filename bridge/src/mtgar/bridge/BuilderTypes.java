// mtg-ar bridge. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * Deck Builder: the creature types in groups a player would look in ("Animals", "Undead and horror"), so nobody reads a wall of 260 names.
 * Every type has exactly one group of its own; some are found in a second one too. A type this list doesn't know (a new set) goes where
 * the creatures it comes with are, and to "Odd ones" when that says nothing: it is never lost.
 */
final class BuilderTypes {
    private BuilderTypes() {}

    /** face = whose picture stands for the group; main = its own types; also = those that are at home elsewhere but looked for here too. */
    record Group(String id, String name, String line, String face, Set<String> main, Set<String> also) {}

    static final String ODD = "odd", FOLK = "folk", WORLDS = "worlds";
    private static Set<String> l(String s) { Set<String> t = new LinkedHashSet<>(); for (String x : s.split(",")) if (!x.isBlank()) t.add(x.trim()); return t; }

    static final List<Group> GROUPS = List.of(
            new Group("dragons", "Dragons and monsters", "Huge, wild and legendary", "Drakuseth, Maw of Flames",
                    l("Dragon, Dinosaur, Hydra, Sphinx, Beast, Sliver, Eldrazi, Phoenix, Griffin, Pegasus, Unicorn, Kirin, Chimera, Drake, Wurm, Kraken, Leviathan, Serpent, Hellion, Kavu, Lhurgoyf, Atog, Nephilim, Beholder, Yeti, Gremlin, Hippogriff, Manticore, Basilisk, Cockatrice, Lammasu, Lamia, Wolverine, Brushwagg, Salamander, Masticore"),
                    l("Turtle, Giant, Demon, Mutant, Crocodile")),
            new Group("animals", "Land animals", "Cats, dogs, rats and more", "Arahbo, Roar of the World",
                    l("Cat, Dog, Wolf, Caribou, Sable, Wombat, Bear, Rat, Fox, Rabbit, Squirrel, Raccoon, Badger, Otter, Horse, Goat, Elk, Elephant, Rhino, Hippo, Camel, Bison, Boar, Ape, Monkey, Lemur, Hyena, Jackal, Weasel, Skunk, Mole, Mouse, Hamster, Hedgehog, Echidna, Bat, Ox, Sheep, Antelope, Llama, Capybara, Sloth, Possum, Armadillo, Porcupine, Beaver, Ferret, Mongoose, Coyote, Aurochs, Giraffe, Kangaroo, Pangolin, Platypus, Varmint, Dreadnought"),
                    l("Dinosaur, Beast, Werewolf, Mount")),
            new Group("water", "Birds, fish and crawlers", "What flies, swims or creeps", "Kastral, the Windcrested",
                    l("Bird, Fish, Shark, Walrus, Camarid, Whale, Octopus, Squid, Jellyfish, Crab, Lobster, Starfish, Nautilus, Trilobite, Turtle, Frog, Snake, Lizard, Crocodile, Spider, Insect, Scorpion, Worm, Leech, Slug, Snail, Mite, Pest, Oyster, Seal, Sponge"),
                    l("Serpent, Kraken, Leviathan, Otter, Salamander, Bat")),
            new Group("fighters", "Humans and fighters", "Knights, pirates, ninjas", "Aragorn, King of Gondor",
                    l("Human, Warrior, Soldier, Knight, Rogue, Assassin, Ninja, Pirate, Samurai, Barbarian, Berserker, Archer, Mercenary, Rebel, Ranger, Scout, Pilot, Monk, Ally, Spy, Survivor, Minion, Nomad, Flagbearer, Deserter, Army, Employee"),
                    l("Officer, Hero, Villain, Citizen, Noble")),
            new Group("wise", "Wizards and townsfolk", "Magic, healing, craft and talk", "Azami, Lady of Scrolls",
                    l("Wizard, Shaman, Rigger, Cleric, Druid, Warlock, Sorcerer, Artificer, Scientist, Advisor, Noble, Bard, Detective, Doctor, Citizen, Peasant, Performer, Mystic, Elder, Spellshaper, Processor, Guest, Monger"),
                    l("Human, Monk, Spy, Officer")),
            new Group(FOLK, "Fantasy folk", "Elves, goblins, merfolk, giants", "Lathril, Blade of the Elves",
                    l("Elf, Goblin, Dwarf, Merfolk, Faerie, Halfling, Orc, Ogre, Troll, Giant, Cyclops, Minotaur, Centaur, Satyr, Dryad, Nymph, Kithkin, Kobold, Kor, Vedalken, Moonfolk, Gnome, Azra, Aetherborn, Tiefling, Gith, Gnoll, Harpy, Gorgon, Siren, Djinn, Efreet, Homunculus, Metathran, Noggle, Ouphe, Surrakar, Thalakos, Dauthi, Soltari, Homarid, Orgg, Bringer"),
                    l("Human, Treefolk, Spirit, Werewolf, Vampire")),
            new Group("undead", "Undead and horror", "Zombies, vampires, demons", "Wilhelt, the Rotcleaver",
                    l("Zombie, Vampire, Nightstalker, Graveborn, Hag, Skeleton, Demon, Devil, Horror, Nightmare, Specter, Shade, Wraith, Werewolf, Imp, Phyrexian, Praetor, Thrull, Spawn, Scarecrow, Licid, Carrier, Drone, Scion, Serf, Reflection"),
                    l("Spirit, Eldrazi, Minion, Bat, Rat")),
            new Group("holy", "Gods, angels and spirits", "From above and beyond", "Avacyn, Angel of Hope",
                    l("God, Angel, Spirit, Zubera, Archon, Avatar, Demigod, Incarnation, Illusion, Shapeshifter, Glimmer"),
                    l("Phoenix, Unicorn, Pegasus, Kirin, Sphinx, Demon")),
            new Group("nature", "Plants and elementals", "Fire, forest and slime", "Omnath, Locus of Rage",
                    l("Elemental, Plant, Spike, Splinter, Treefolk, Fungus, Saproling, Ooze, Weird, Fractal, Sand, Orb, Prism, Balloon, Volver, Pincher, Tentacle, Germ"),
                    l("Dryad, Spirit, Nymph, Beast")),
            new Group("machines", "Machines", "Robots, golems, living toys", "Urza, Lord High Artificer",
                    l("Construct, Robot, Golem, Thopter, Myr, Android, Juggernaut, Toy, Servo, Pentavite, Tetravite, Triskelavite, Assembly-Worker, Gargoyle, Drix, Blinkmoth, Sculpture, Synth, C'tan, Dalek, Cyberman, Borg"),
                    l("Artificer, Scarecrow, Gnome, Phyrexian, Pilot, Necron")),
            new Group("trek", "Star Trek", "Vulcans, Klingons, the crew", "Captain Jean-Luc Picard",
                    l("Officer, Vulcan, Excalbian, Melkotian, Na'kuhl, Talosian, Tosk, Klingon, Romulan, Bajoran, Betazoid, Cardassian, Ferengi, Trill, Aenar, Andorian, Brikar, Caitian, Denobulan, Edosian, El-Aurian, Illyrian, Kelpien, Kwejian, Lanthanite, Medusan, Ocampa, Orion, Talaxian, Tamarian, Tribble, Vau-N'Akat, Gorn, Tellarite, Q, Hirogen, Bolian, Jem'Hadar, Vorta, Tholian, Xindi"),
                    l("Android, Borg, Synth, Symbiote, Scientist, Pilot")),
            new Group(WORLDS, "Heroes and other worlds", "Marvel, Doctor Who and more", "The Tenth Doctor",
                    l("Mutant, Eternal, Shi'ar, Mindless-One, Hero, Villain, Time Lord, Alien, Skrull, Kree, Inhuman, Gamma, Symbiote, Utrom, Astartes, Necron, Tyranid, Primarch, Inquisitor, Custodes, Moogle, Qu"),
                    l("Doctor, Dalek, Cyberman, Turtle, Detective, Ranger, Halfling")),
            new Group(ODD, "Odd ones", "Everything else", "Phelddagrif",
                    l("Phelddagrif, Egg, Inkling, Wall, Clown, Coward, Mount, Eye, Gamer"),
                    l("Toy, Tribble, Hamster, Fractal, Echidna, Shapeshifter")));

    private static final Map<String, Group> HOME = new HashMap<>();
    static { for (Group g : GROUPS) for (String t : g.main()) { Group old = HOME.put(t, g); if (old != null && old != g) throw new IllegalStateException(t + " is in " + old.id() + " and in " + g.id()); } }

    /** The one group a type belongs to; with = how often each other type stands beside it on creatures (only asked for unknown ones). */
    static Group home(String type, Map<String, Integer> with) {
        Group g = HOME.get(type);
        if (g != null) return g;
        Map<Group, Integer> n = new LinkedHashMap<>();
        int all = 0, jobs = 0;
        for (Map.Entry<String, Integer> e : with.entrySet()) {
            Group h = HOME.get(e.getKey());
            if (h == null || e.getKey().equals("Human")) continue;
            all += e.getValue();
            n.merge(h, e.getValue(), Integer::sum);
            if (h.id().equals("fighters") || h.id().equals("wise") || e.getKey().equals("Hero") || e.getKey().equals("Villain")) jobs += e.getValue();
        }
        if (all > 0 && jobs * 2 > all) return byId(with.containsKey("Hero") || with.containsKey("Villain") || with.containsKey("Officer") ? WORLDS : FOLK);   // "Kelpien Officer", "Noggle Warrior": a people with jobs
        return n.entrySet().stream().filter(e -> !e.getKey().id().equals(ODD)).max(Comparator.comparingInt((Map.Entry<Group, Integer> e) -> e.getValue()).thenComparing(e -> -GROUPS.indexOf(e.getKey()))).map(Map.Entry::getKey).orElse(byId(ODD));
    }
    static Group byId(String id) { for (Group g : GROUPS) if (g.id().equals(id)) return g; return null; }

    /** The types beside a type on its own creatures. */
    static Map<String, Integer> beside(String type) {
        Map<String, Integer> m = new HashMap<>();
        BitSet b = BuilderPool.tribeCreatures(type);
        for (int i = b.nextSetBit(0); i >= 0; i = b.nextSetBit(i + 1)) {
            Set<String> t = BuilderPool.cards().get(i).rules.getType().getCreatureTypes();
            if (t.contains(type)) for (String x : t) if (!x.equals(type)) m.merge(x, 1, Integer::sum);
        }
        return m;
    }

    // ------------------------------------------------------------------ for the page

    /** The groups in their order: {id, name, line, face}. */
    static JsonArray groups() {
        JsonArray a = new JsonArray();
        for (Group g : GROUPS) {
            JsonObject o = new JsonObject();
            o.addProperty("id", g.id()); o.addProperty("name", g.name()); o.addProperty("line", g.line()); o.addProperty("face", g.face());
            a.add(o);
        }
        return a;
    }

    /** Adds to each type its groups ("in", its own first) and whose picture shows it ("face"): a well-known commander of that type, nobody twice. */
    static void tell(JsonArray types) {
        List<JsonObject> l = new ArrayList<>();
        types.forEach(e -> l.add(e.getAsJsonObject()));
        l.sort(Comparator.comparingInt((JsonObject o) -> -o.get("n").getAsInt()));
        Set<String> taken = new HashSet<>();
        for (Group g : GROUPS) taken.add(g.face());
        for (JsonObject o : l) {
            String type = o.get("id").getAsString();
            JsonArray in = new JsonArray();
            Group h = home(type, HOME.containsKey(type) ? Map.of() : beside(type));
            in.add(h.id());
            for (Group g : GROUPS) if (g != h && g.also().contains(type)) in.add(g.id());
            o.add("in", in);
            CommanderList.Lead best = null;
            double most = -1;
            BitSet these = BuilderPool.typed(type);
            for (CommanderList.Lead x : CommanderList.all()) {
                if (!these.get(x.c.id) || taken.contains(x.c.name)) continue;
                Set<String> t = x.c.rules.getType().getCreatureTypes();
                double v = x.fame + (x.wants.tribes.contains(type) ? 0.6 : 0) - 0.12 * (t.size() - 1);
                if (v > most) { most = v; best = x; }
            }
            if (best != null) { taken.add(best.c.name); o.addProperty("face", best.c.name); }
        }
    }
}
