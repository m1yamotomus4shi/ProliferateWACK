// mtg-ar bridge tests. Copyright (C) 2026 Smiles. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.List;

import forge.ai.LobbyPlayerAi;
import forge.deck.Deck;
import forge.game.Game;
import forge.game.GameRules;
import forge.game.GameStage;
import forge.game.GameType;
import forge.game.Match;
import forge.game.ability.ApiType;
import forge.game.card.Card;
import forge.game.card.CounterEnumType;
import forge.game.phase.PhaseType;
import forge.game.player.Player;
import forge.game.player.RegisteredPlayer;
import forge.game.spellability.AbilitySub;
import forge.game.spellability.SpellAbility;
import forge.game.zone.ZoneType;
import forge.model.FModel;

/** Shadrix Silverquill's "target player puts a counter on each creature they control" without its player: the game went down with it (Dec 27, 2026, an AI table). LiveTests countersWithoutPlayer. */
final class CountersTargetTests {
    private CountersTargetTests() {}

    // ---- a small game between AI seats

    private static Game game(int players, PhaseType phase, int active, GameType... variant) {
        List<RegisteredPlayer> seats = new ArrayList<>();
        for (int i = 0; i < players; i++) seats.add(new RegisteredPlayer(new Deck()).setPlayer(new LobbyPlayerAi("P" + i, null)));
        GameRules rules = new GameRules(GameType.Constructed);
        for (GameType v : variant) rules.addAppliedVariant(v);
        Game g = new Game(seats, rules, new Match(rules, seats, "Test"));
        g.setAge(GameStage.Play);
        g.AI_TIMEOUT = 20;
        for (Player p : g.getPlayers()) for (int i = 0; i < 12; i++) put("Runeclaw Bear", p, ZoneType.Library);
        g.setStartingPlayer(g.getPlayers().get(active));
        g.getPhaseHandler().devModeSet(phase, g.getPlayers().get(active));
        g.getPhaseHandler().onStackResolved();
        return g;
    }

    private static Card put(String name, Player p, ZoneType zone) {
        Card c = Card.fromPaperCard(FModel.getMagicDb().getCommonCards().getCard(name), p);
        c.setGameTimestamp(p.getGame().getNextTimestamp());
        p.getZone(zone).add(c);
        if (zone == ZoneType.Battlefield) c.setSickness(false);
        return c;
    }

    private static void settle(Game g) { g.getAction().checkStateEffects(true); }

    /** 0.3.8: two creatures hold control of each other, and one goes to a third player: the game ended with a stack overflow (a game of the host-switch tests, seed 711). */
    static void controlCircle() throws Exception {
        Game g = game(3, PhaseType.MAIN1, 0);
        Player a = g.getPlayers().get(0), b = g.getPlayers().get(1), c = g.getPlayers().get(2);
        Card one = put("Runeclaw Bear", b, ZoneType.Battlefield), two = put("Grizzly Bears", c, ZoneType.Battlefield);
        settle(g);
        long t1 = g.getNextTimestamp(), t2 = g.getNextTimestamp();
        one.addTempController(a, t1);   // as long as two stays where it is
        two.addTempController(a, t2);   // as long as one stays where it is
        g.getAction().controllerChangeZoneCorrection(one);
        g.getAction().controllerChangeZoneCorrection(two);
        LiveTests.check(one.getController() == a && two.getController() == a, "both are the first player's");
        one.addChangeControllerCommand(back(two, t2));
        two.addChangeControllerCommand(back(one, t1));
        one.addTempController(c, g.getNextTimestamp());
        try { g.getAction().controllerChangeZoneCorrection(one); } catch (StackOverflowError e) { throw new AssertionError("the two hand each other back without end"); }
        for (Card x : List.of(one, two)) {
            long there = g.getPlayers().stream().mapToLong(p -> p.getZone(ZoneType.Battlefield).getCards().stream().filter(y -> y == x).count()).sum();
            LiveTests.check(x.getController() == c && there == 1 && g.getZoneOf(x) == c.getZone(ZoneType.Battlefield), x + ": " + x.getController() + ", on the battlefield " + there + " times, " + g.getZoneOf(x));
        }
    }

    /** 0.3.8: a Room lies face down (manifest dread) and gets a token copy, or it becomes a copy of a bear: the halves are gone, and the game ended with an error (PreconSoak, seed 2833421). */
    static void halvesGone() throws Exception {
        Game g = game(3, PhaseType.MAIN1, 0);
        Player a = g.getPlayers().get(0), b = g.getPlayers().get(1);
        Card down = put("Bottomless Pool", b, ZoneType.Battlefield), bear = put("Runeclaw Bear", a, ZoneType.Battlefield), room = put("Bottomless Pool", a, ZoneType.Battlefield);
        Card counterpart = put("Cackling Counterpart", a, ZoneType.Hand);
        settle(g);
        LiveTests.check(down.isSplitCard() && room.isSplitCard(), "a Room has two halves");
        down.turnFaceDown(true);
        down.updateStateForView();
        var sa = counterpart.getFirstSpellAbility();
        sa.setActivatingPlayer(a);
        Card copy = forge.game.ability.effects.CopyPermanentEffect.getProtoType(sa, down, a);
        copy.updateStateForView();
        LiveTests.check(copy.isToken() && !copy.isSplitCard() && copy.getNetPower() == 2 && copy.getCMC() == 0, "the copy of the face-down card is a 2/2 without halves: " + copy + " " + copy.getNetPower() + ", " + copy.getCMC());
        LiveTests.check(forge.game.card.CardCopyService.getLKICopy(copy).getCMC() == 0, "and so is what the game remembers of it");
        Card both = forge.game.ability.effects.CopyPermanentEffect.getProtoType(sa, room, a);
        LiveTests.check(both.isSplitCard(), "the copy of an open Room keeps its halves");
        room.addCloneState(forge.game.card.CardFactory.getCloneStates(bear, room, sa), g.getNextTimestamp());
        room.updateStateForView();
        LiveTests.check(!room.isSplitCard() && room.getCMC() == 2, "a Room that is a copy of a bear now has the bear's cost: " + room.getCMC());
    }

    /** What "for as long as you control ..." does when that ends (ControlGainEffect.getLoseControlCommand). */
    private static forge.GameCommand back(Card held, long since) {
        return new forge.GameCommand() {
            @Override public void run() {
                held.removeTempController(since);
                held.getGame().getAction().controllerChangeZoneCorrection(held);
            }
        };
    }

    static void countersWithoutPlayer() throws Exception {
        for (boolean target : new boolean[] { true, false }) {
            Game g = game(3, PhaseType.COMBAT_BEGIN, 0);
            Player me = g.getPlayers().get(0), rival = g.getPlayers().get(1);
            Card dragon = put("Shadrix Silverquill", me, ZoneType.Battlefield), bear = put("Runeclaw Bear", rival, ZoneType.Battlefield);
            settle(g);
            SpellAbility charm = dragon.getTriggers().get(0).ensureAbility();
            AbilitySub counters = charm.getAdditionalAbilityList("Choices").stream().filter(s -> s.getApi() == ApiType.PutCounterAll).findFirst().orElseThrow();
            charm.setActivatingPlayer(me);
            charm.setSubAbility(counters);   // as a chosen mode
            counters.setActivatingPlayer(me);
            if (target) counters.getTargets().add(rival);
            counters.resolve();
            int on = bear.getCounters(CounterEnumType.P1P1), own = dragon.getCounters(CounterEnumType.P1P1);
            LiveTests.check(on == (target ? 1 : 0) && own == 0, (target ? "a target player" : "no target player") + ": " + on + " counters on their Bear, " + own + " on the Dragon, no error");
        }
    }

    /** Arcbond's creature dies of the damage and still deals it: the engine had lost it, and the game broke off. */
    static void arcbondDies() throws Exception {
        String lib = "p0library=" + "Mountain;".repeat(19) + "Mountain", theirs = "p1library=" + "Forest;".repeat(19) + "Forest";
        var arcbond = AiChoiceTests.castAt("Arcbond", "Hill Giant");
        var bolt = AiChoiceTests.castAt("Lightning Bolt", "Hill Giant");
        AiChoiceTests.Seat arc = AiChoiceTests.board(2, 2, d -> { var first = arcbond.apply(d); return first != null ? first : bolt.apply(d); },
                "p0hand=Arcbond;Lightning Bolt", "p0battlefield=Mountain;Mountain;Mountain;Mountain;Hill Giant", "p1battlefield=Forest;Grizzly Bears", lib, theirs);
        LiveTests.check(arc.life("You") == arc.life("Opponent") && arc.life("You") < 40 && arc.on("Opponent", "Grizzly Bears") == 0,
                "Arcbond on a creature that dies of it: " + arc.life("You") + " and " + arc.life("Opponent") + " " + arc.log);
    }
}
