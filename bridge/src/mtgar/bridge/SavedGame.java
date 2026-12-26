// Proliferate (fork). Copyright (C) 2026 WACK Version contributors. GPL-3.0-or-later (see NOTICE.md).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import com.google.common.collect.HashMultiset;
import com.google.common.collect.Multiset;
import com.google.common.eventbus.Subscribe;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import forge.StaticData;
import forge.ai.PlayerControllerAi;
import forge.card.CardStateName;
import forge.card.GamePieceType;
import forge.game.Game;
import forge.game.GameEntity;
import forge.game.GameLogEntryType;
import forge.game.ability.ApiType;
import forge.game.card.Card;
import forge.game.card.CardCloneStates;
import forge.game.card.CardCollection;
import forge.game.card.CardFactory;
import forge.game.card.CounterType;
import forge.game.event.GameEventTurnPhase;
import forge.game.phase.PhaseType;
import forge.game.player.Player;
import forge.game.spellability.SpellAbility;
import forge.game.zone.PlayerZone;
import forge.game.zone.ZoneType;
import forge.item.IPaperCard;
import forge.item.PaperCard;
import forge.item.PaperToken;

/**
 * Continue a friends' game after the host's app closed. At the start of every turn (untapped, nothing triggered yet) the
 * whole table is written down as JSON; restore() puts a new game into that state and the turn's upkeep begins again.
 *
 * Forge's own GameState (its puzzle format) is not used: it leaves out commander damage and tax, players who are out,
 * tokens' abilities and copies, and it plays every permanent again, which asks each "as this enters" question once more.
 *
 * Not kept (a card's own text always is): what a spell said for "the rest of the game" or "until your next turn", extra
 * turns, emblems. lost() names the emblems and effects, so the players know.
 */
final class SavedGame {
    /** What LiveGame needs: the state to begin from (null = a new game) and who gets each turn's state (null = nobody). */
    record Keep(JsonObject from, Consumer<JsonObject> onTurn) {}

    private static final ZoneType[] ZONES = {ZoneType.Command, ZoneType.Battlefield, ZoneType.Hand, ZoneType.Graveyard,
            ZoneType.Library, ZoneType.Exile, ZoneType.Sideboard};

    /** Tests only: adds what a card looks like in play (its size, its words) to compare before and after. */
    static java.util.function.BiConsumer<Card, JsonObject> probe;

    private SavedGame() {}

    // ------------------------------------------------------------------ writing

    /** Subscribed to the game: every turn's upkeep, before its triggers. */
    static final class TurnSaver {
        private final Game game;
        private final Consumer<JsonObject> to;
        TurnSaver(Game game, Consumer<JsonObject> to) { this.game = game; this.to = to; }

        @Subscribe
        public void phase(GameEventTurnPhase ev) {
            if (ev.phase() != PhaseType.UPKEEP || game.isGameOver()) return;
            try {
                to.accept(capture(game));
            } catch (RuntimeException e) {
                System.err.println("[save] this turn was not saved: " + e);   // the game goes on; the last turn's save stays
            }
        }
    }

    static JsonObject capture(Game game) {
        List<Player> all = new ArrayList<>(game.getRegisteredPlayers());
        JsonObject o = new JsonObject();
        o.addProperty("turn", game.getPhaseHandler().getTurn());
        o.addProperty("active", all.indexOf(game.getPhaseHandler().getPlayerTurn()));
        if (game.getDayTime() != null) o.addProperty("night", game.getDayTime());
        if (game.getMonarch() != null) { o.addProperty("monarch", all.indexOf(game.getMonarch())); o.addProperty("monarchSet", game.getMonarch().getMonarchSet()); }
        if (game.getHasInitiative() != null) { o.addProperty("initiative", all.indexOf(game.getHasInitiative())); o.addProperty("initiativeSet", game.getHasInitiative().getInitiativeSet()); }
        JsonArray players = new JsonArray(), lost = new JsonArray();
        for (Player p : all) {
            JsonObject j = new JsonObject();
            j.addProperty("name", p.getName());
            players.add(j);
            if (p.hasLost() || !game.getPlayers().contains(p)) { j.addProperty("out", true); continue; }
            j.addProperty("life", p.getLife());
            if (!p.getCounters().isEmpty()) j.add("counters", counters(p.getCounters()));
            if (p.getNumRingTemptedYou() > 0) j.addProperty("ring", p.getNumRingTemptedYou());
            if (p.getSpeed() > 0) j.addProperty("speed", p.getSpeed());
            if (p.hasBlessing()) j.addProperty("blessing", true);
            JsonArray hits = new JsonArray(), casts = new JsonArray();
            List<Map.Entry<Card, Integer>> dealt = new ArrayList<>();
            for (Map.Entry<Card, Integer> e : p.getCommanderDamage()) if (!e.getKey().getOwner().hasLost()) dealt.add(e);   // a player who is out took it along
            dealt.sort(java.util.Comparator.comparingInt(e -> all.indexOf(e.getKey().getOwner()) * 100_000 + e.getKey().getId()));
            for (Map.Entry<Card, Integer> e : dealt) {
                JsonObject h = new JsonObject();
                h.addProperty("owner", all.indexOf(e.getKey().getOwner()));
                h.addProperty("card", printed(e.getKey()));
                h.addProperty("n", e.getValue());
                hits.add(h);
            }
            List<Card> own = new ArrayList<>(p.getCommanders());
            own.sort(java.util.Comparator.comparing(SavedGame::printed));
            for (Card c : own) {
                if (p.getCommanderCast(c) == 0) continue;
                JsonObject h = new JsonObject();
                h.addProperty("card", printed(c));
                h.addProperty("n", p.getCommanderCast(c));
                casts.add(h);
            }
            if (!hits.isEmpty()) j.add("commanderDamage", hits);
            if (!casts.isEmpty()) j.add("commanderCasts", casts);
            JsonObject zones = new JsonObject();
            for (ZoneType zt : ZONES) {
                PlayerZone z = p.getZone(zt);
                if (z == null) continue;
                JsonArray cards = new JsonArray();
                for (Card c : z.getCards(false)) {
                    JsonObject cj = card(c, zt, all);
                    if (cj != null) cards.add(cj);
                    else if (c.getName().startsWith("Emblem") || c.isEmblem()) lost.add(p.getName() + ": " + c.getName());
                }
                if (!cards.isEmpty()) zones.add(zt.name(), cards);
            }
            j.add("zones", zones);
        }
        o.add("players", players);
        if (!lost.isEmpty()) o.add("lost", lost);
        return o;
    }

    private static String printed(Card c) { return c.getPaperCard() == null ? c.getName() : c.getPaperCard().getName(); }

    private static JsonObject counters(Multiset<CounterType> counters) {
        JsonObject o = new JsonObject();
        for (Multiset.Entry<CounterType> e : counters.entrySet()) o.addProperty(e.getElement().toString(), e.getCount());
        return o;
    }

    private static void ids(JsonObject o, String key, Iterable<Card> cards) {
        JsonArray a = new JsonArray();
        for (Card c : cards) a.add(c.getId());
        if (!a.isEmpty()) o.add(key, a);
    }

    /** One card, or null for something that is not a card (an effect in the command zone). */
    private static JsonObject card(Card c, ZoneType zt, List<Player> all) {
        JsonObject o = new JsonObject();
        IPaperCard paper = (c.hasMergedCard() ? c.getTopMergedCard() : c).getPaperCard();
        if (c.isImmutable() || c.getGamePieceType() != GamePieceType.CARD && !c.isToken() || paper == null && !c.isToken()) return null;
        o.addProperty("i", c.getId());
        o.addProperty("n", paper == null ? c.getName() : paper instanceof PaperToken ? tokenScript(paper) : paper.getName());
        if (paper instanceof PaperToken) o.addProperty("token", true);
        if (paper != null) {
            o.addProperty("s", paper.getEdition());
            o.addProperty("a", paper.getArtIndex());
            if (paper.isFoil()) o.addProperty("f", true);
        }
        if (c.isToken()) {
            o.addProperty("t", true);
            // an army's or a fractal's size is set when it is made: the printed token doesn't have it
            if (c.isCreature()) { o.addProperty("p", c.getState(CardStateName.Original).getBasePower()); o.addProperty("h", c.getState(CardStateName.Original).getBaseToughness()); }
        }
        if (c.isCommander()) o.addProperty("cmd", true);
        if (!c.getUnlockedRooms().isEmpty()) {
            JsonArray a = new JsonArray();
            for (CardStateName s : c.getUnlockedRooms()) a.add(s.name());
            o.add("rooms", a);
        }
        if (zt != ZoneType.Battlefield && zt != ZoneType.Exile && zt != ZoneType.Command) return o;
        if (!c.getCounters().isEmpty()) o.add("c", counters(c.getCounters()));
        remembered(o, c, all);
        if (c.isFaceDown()) o.addProperty("down", c.isManifested() ? "manifest" : c.isCloaked() ? "cloak" : "yes");
        if (zt == ZoneType.Exile) {
            if (c.getExiledWith() != null) o.addProperty("with", c.getExiledWith().getId());
            if (c.isForetold()) o.addProperty("foretold", true);
            if (c.isPlotted()) o.addProperty("plotted", true);
            if (c.isAdventureCard() && !c.isFaceDown() && c.equals(c.getExiledWith())) o.addProperty("adventure", true);
            return o;
        }
        if (zt == ZoneType.Command) return o;
        if (probe != null) probe.accept(c, o);
        if (c.getOwner() != c.getController()) o.addProperty("owner", all.indexOf(c.getOwner()));
        o.addProperty("since", c.getTurnInZone());
        if (c.isTapped()) o.addProperty("tap", true);
        if (c.hasSickness()) o.addProperty("sick", true);
        if (c.isRingBearer()) o.addProperty("ring", true);
        if (c.isRenowned()) o.addProperty("renowned", true);
        if (c.isSolved()) o.addProperty("solved", true);
        if (c.isSuspected()) o.addProperty("suspected", true);
        if (c.isMonstrous()) o.addProperty("monstrous", true);
        if (c.isHarnessed()) o.addProperty("harnessed", true);
        if (c.isPhasedOut()) o.addProperty("phased", all.indexOf(c.getPhasedOut()));
        if (c.getDamage() > 0) o.addProperty("dmg", c.getDamage());
        if (c.getClassLevel() > 1) o.addProperty("level", c.getClassLevel());
        CardStateName st = c.getCurrentStateName();
        if (!c.isFaceDown() && (st == CardStateName.Flipped || st == CardStateName.Meld || st == CardStateName.Backside)) o.addProperty("state", st.name());
        if (st == CardStateName.Meld && c.getMeldedWith() != null) o.addProperty("meld", c.getMeldedWith().getPaperCard().getName());
        if (c.hasMergedCard()) {
            JsonArray a = new JsonArray();
            for (Card m : c.getMergedCards()) if (m != c.getTopMergedCard()) a.add(m.getPaperCard().getName());
            o.add("merged", a);
        } else if (c.isCloned()) {
            o.addProperty("copy", c.getState(CardStateName.Original).getName());   // Clone: the card it has become
        }
        if (c.getPlayerAttachedTo() != null) o.addProperty("onPlayer", all.indexOf(c.getPlayerAttachedTo()));
        else if (c.getEntityAttachedTo() != null) o.addProperty("on", c.getEntityAttachedTo().getId());
        return o;
    }

    private static String tokenScript(IPaperCard p) {
        // "w_1_1_soldier|ONC|7": the script's name is the first part of the picture's key
        String key = p.getImageKey(false);
        key = key.startsWith("t:") ? key.substring(2) : key;
        int bar = key.indexOf('|');
        return bar < 0 ? key : key.substring(0, bar);
    }

    private static void remembered(JsonObject o, Card c, List<Player> all) {
        JsonArray cards = new JsonArray(), players = new JsonArray();
        for (Object r : c.getRemembered()) {
            if (r instanceof Card rc) cards.add(rc.getId());
            else if (r instanceof Player rp) players.add(all.indexOf(rp));
        }
        if (!cards.isEmpty()) o.add("mem", cards);
        if (!players.isEmpty()) o.add("memPlayers", players);
        ids(o, "imprint", c.getImprintedCards());
        ids(o, "chosen", c.getChosenCards());
        if (c.hasChosenColor()) { JsonArray a = new JsonArray(); for (String s : c.getChosenColors()) a.add(s); o.add("color", a); }
        if (c.hasChosenType()) o.addProperty("type", c.getChosenType());
        if (c.hasChosenType2()) o.addProperty("type2", c.getChosenType2());
        if (c.getChosenPlayer() != null) o.addProperty("player", all.indexOf(c.getChosenPlayer()));
        if (c.getChosenNumber() != null) o.addProperty("number", c.getChosenNumber());
        if (c.getChosenMode() != null && !c.getChosenMode().isEmpty()) o.addProperty("mode", c.getChosenMode());
        if (!c.getNamedCards().isEmpty()) { JsonArray a = new JsonArray(); for (String s : c.getNamedCards()) a.add(s); o.add("named", a); }
    }

    // ------------------------------------------------------------------ reading

    /**
     * Before the game starts: nobody is asked about hands, mulligans or who begins (all of it is thrown away). Forge's AI
     * answers for everybody until restore(), which gives the seats back.
     */
    static Runnable quietStart(Game game) {
        Map<Player, Long> held = new LinkedHashMap<>();
        for (Player p : game.getPlayers()) {
            long ts = game.getNextTimestamp();
            p.addController(ts, p, new PlayerControllerAi(game, p, p.getLobbyPlayer()), false);
            held.put(p, ts);
        }
        return () -> held.forEach((p, ts) -> p.removeController(ts, false));
    }

    /** Runs in the first untap step of the new game, on its thread. */
    static void restore(Game game, JsonObject from) {
        List<Player> all = new ArrayList<>(game.getRegisteredPlayers());
        JsonArray players = from.getAsJsonArray("players");
        if (players.size() != all.size()) throw new IllegalArgumentException("The saved game has " + players.size() + " players, not " + all.size() + ".");
        int turn = from.get("turn").getAsInt();
        game.getStack().setFrozen(true);
        game.getTriggerHandler().setSuppressAllTriggers(true);
        game.getPhaseHandler().devModeSet(PhaseType.UNTAP, all.get(from.get("active").getAsInt()), true, turn);

        Map<Integer, Card> byId = new HashMap<>();
        Map<Card, JsonObject> made = new LinkedHashMap<>();
        List<String> gone = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            Player p = all.get(i);
            for (ZoneType zt : ZONES) p.getZone(zt).removeAllCards(true);
            p.getCommanders().clear();
            p.clearTheRing();
            p.resetCommanderStats();
            p.clearCounters();
        }
        Map<PlayerZone, CardCollection> fill = new LinkedHashMap<>();
        for (int i = 0; i < all.size(); i++) {
            Player p = all.get(i);
            JsonObject j = players.get(i).getAsJsonObject();
            if (j.has("out")) continue;
            for (Map.Entry<String, JsonElement> z : j.getAsJsonObject("zones").entrySet()) {
                CardCollection cards = new CardCollection();
                for (JsonElement e : z.getValue().getAsJsonArray()) {
                    JsonObject cj = e.getAsJsonObject();
                    Player owner = cj.has("owner") ? all.get(cj.get("owner").getAsInt()) : p;
                    Card c = make(game, cj, owner);
                    if (c == null) { gone.add(cj.get("n").getAsString()); continue; }
                    byId.put(cj.get("i").getAsInt(), c);
                    made.put(c, cj);
                    if (cj.has("cmd")) owner.addCommander(c);
                    cards.add(c);
                }
                fill.put(p.getZone(ZoneType.valueOf(z.getKey())), cards);
            }
        }
        fill.forEach(PlayerZone::setCards);   // straight into place: nothing "enters", so nobody is asked anything
        for (Map.Entry<Card, JsonObject> e : made.entrySet()) if (e.getValue().has("owner")) e.getKey().setController(e.getKey().getZone().getPlayer(), game.getNextTimestamp());
        for (Map.Entry<Card, JsonObject> e : made.entrySet()) details(game, all, byId, e.getKey(), e.getValue());
        for (Map.Entry<Card, JsonObject> e : made.entrySet()) {   // once everything has its face
            JsonObject cj = e.getValue();
            Card c = e.getKey();
            if (cj.has("on") && byId.get(cj.get("on").getAsInt()) != null) attach(c, byId.get(cj.get("on").getAsInt()));
            else if (cj.has("onPlayer")) attach(c, all.get(cj.get("onPlayer").getAsInt()));
            c.setTapped(cj.has("tap"));
            c.setSickness(cj.has("sick"));
            if (cj.has("since")) c.setTurnInZone(cj.get("since").getAsInt());
            if (cj.has("dmg")) c.setDamage(cj.get("dmg").getAsInt());
        }

        for (int i = 0; i < all.size(); i++) {
            Player p = all.get(i);
            JsonObject j = players.get(i).getAsJsonObject();
            if (j.has("out")) { p.setLife(0, null); continue; }   // the first check puts them out again
            p.setLife(j.get("life").getAsInt(), null);
            p.setLandsPlayedThisTurn(0);
            if (j.has("counters")) putCounters(p, j.getAsJsonObject("counters"));
            if (!p.getCommanders().isEmpty()) p.createCommanderEffect();
            if (j.has("ring")) {
                p.setNumRingTemptedYou(j.get("ring").getAsInt());
                for (int l = 1; l <= Math.min(4, j.get("ring").getAsInt()); l++) p.setRingLevel(l);
            }
            if (j.has("speed")) { p.setSpeed(j.get("speed").getAsInt()); p.createSpeedEffect(); }
            if (j.has("blessing")) p.setBlessing(true, "");
            if (j.has("commanderCasts")) for (JsonElement e : j.getAsJsonArray("commanderCasts")) {
                Card c = commander(p, e.getAsJsonObject());
                for (int k = e.getAsJsonObject().get("n").getAsInt(); c != null && k > 0; k--) p.incCommanderCast(c);
            }
            if (j.has("commanderDamage")) for (JsonElement e : j.getAsJsonArray("commanderDamage")) {
                int owner = e.getAsJsonObject().get("owner").getAsInt();
                Card c = owner < 0 ? null : commander(all.get(owner), e.getAsJsonObject());
                if (c != null) p.addCommanderDamage(c, e.getAsJsonObject().get("n").getAsInt());
            }
        }
        if (from.has("night")) game.setDayTime(from.get("night").getAsBoolean());
        if (from.has("monarch")) game.getAction().becomeMonarch(all.get(from.get("monarch").getAsInt()), text(from, "monarchSet"));
        if (from.has("initiative")) game.getAction().takeInitiative(all.get(from.get("initiative").getAsInt()), text(from, "initiativeSet"));

        game.getTriggerHandler().setSuppressAllTriggers(false);
        game.getStack().unfreezeStack();
        game.getAction().checkStateEffects(true);
        game.copyLastState();
        game.stashGameState();
        game.getGameLog().truncateTo(0);   // the hands nobody ever had
        game.getGameLog().add(GameLogEntryType.INFORMATION, "The game continues from turn " + turn + ".");
        if (from.has("lost")) for (JsonElement e : from.getAsJsonArray("lost")) gone.add(e.getAsString());
        if (!gone.isEmpty()) game.getGameLog().add(GameLogEntryType.INFORMATION, "Could not be brought back: " + String.join(", ", gone) + ".");
        if (!game.isGameOver()) game.getPhaseHandler().devAdvanceToPhase(PhaseType.UPKEEP);   // its triggers happen now
    }

    private static String text(JsonObject o, String key) { return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : ""; }

    private static Card commander(Player owner, JsonObject j) {
        for (Card c : owner.getCommanders()) if (printed(c).equals(j.get("card").getAsString())) return c;
        return null;
    }

    private static Card make(Game game, JsonObject cj, Player owner) {
        String name = cj.get("n").getAsString(), set = text(cj, "s");
        if (cj.has("token")) {
            PaperToken t = StaticData.instance().getAllTokens().getToken(name, set);
            if (t == null) return null;
            Card c = CardFactory.getCard(t, owner, game);
            size(c, cj);
            return c;
        }
        PaperCard pc = paper(name + (cj.has("f") ? "+" : ""), set, cj.has("a") ? cj.get("a").getAsInt() : -1);
        if (pc == null) return null;
        Card c = Card.fromPaperCard(pc, owner);
        if (cj.has("t")) {   // a token that is a copy of a card
            c.setGamePieceType(GamePieceType.TOKEN);
            c.setCopiedPermanent(c);
            size(c, cj);
        }
        return c;
    }

    private static void size(Card c, JsonObject cj) {
        if (!cj.has("p")) return;
        if (c.getBasePower() != cj.get("p").getAsInt()) c.setBasePower(cj.get("p").getAsInt());
        if (c.getBaseToughness() != cj.get("h").getAsInt()) c.setBaseToughness(cj.get("h").getAsInt());
    }

    private static PaperCard paper(String name, String set, int art) {
        PaperCard pc = set.isEmpty() ? null : StaticData.instance().getCommonCards().getCard(name, set, art);
        return pc != null ? pc : StaticData.instance().getCommonCards().getCard(name);
    }

    private static void putCounters(GameEntity e, JsonObject counters) {
        e.setCounters(HashMultiset.create());
        for (Map.Entry<String, JsonElement> c : counters.entrySet())
            e.addCounterInternal(CounterType.getType(c.getKey()), c.getValue().getAsInt(), null, false, null, null);
    }

    private static void attach(Card c, GameEntity to) {
        if (c.isAttachment() || c.isAura()) c.attachToEntity(to, null, true);
    }

    private static List<Card> cards(JsonObject cj, String key, Map<Integer, Card> byId) {
        List<Card> out = new ArrayList<>();
        if (cj.has(key)) for (JsonElement e : cj.getAsJsonArray(key)) if (byId.get(e.getAsInt()) != null) out.add(byId.get(e.getAsInt()));
        return out;
    }

    private static List<String> strings(JsonObject cj, String key) {
        List<String> out = new ArrayList<>();
        for (JsonElement e : cj.getAsJsonArray(key)) out.add(e.getAsString());
        return out;
    }

    private static void details(Game game, List<Player> all, Map<Integer, Card> byId, Card c, JsonObject cj) {
        if (cj.has("copy")) {
            PaperCard pc = paper(cj.get("copy").getAsString(), "", -1);
            if (pc != null) {
                Card seen = Card.fromPaperCard(pc, c.getOwner());
                CardCloneStates states = CardFactory.getCloneStates(seen, c, new SpellAbility.EmptySa(ApiType.Clone, c));
                c.addCloneState(states, game.getNextTimestamp());
            }
        }
        if (cj.has("merged")) for (String n : strings(cj, "merged")) {   // mutate: as GameState puts the pile together
            PaperCard pc = paper(n, "", -1);
            if (pc == null) continue;
            Card under = Card.fromPaperCard(pc, c.getOwner());
            under.setMergedToCard(c);
            if (!c.hasMergedCard()) c.addMergedCard(c);
            c.addMergedCard(under);
            c.removeMutatedStates();
            long ts = game.getNextTimestamp();
            c.setMutatedTimestamp(ts);
            c.addCloneState(CardFactory.getMutatedCloneStates(c, null), ts);
            c.setTimesMutated(c.getTimesMutated() + 1);
        }
        if (cj.has("meld")) {
            PaperCard pc = paper(cj.get("meld").getAsString(), "", -1);
            if (pc != null) c.setMeldedWith(Card.fromPaperCard(pc, c.getOwner()));
        }
        if (cj.has("state")) {
            CardStateName st = CardStateName.valueOf(cj.get("state").getAsString());
            c.setState(st, true);
            if (st != CardStateName.Flipped) c.setBackSide(true);
        }
        if (cj.has("down")) {
            String how = cj.get("down").getAsString();
            c.turnFaceDown(true);
            if (how.equals("manifest")) c.setManifested(new SpellAbility.EmptySa(ApiType.Manifest, c));
            if (how.equals("cloak")) c.setCloaked(new SpellAbility.EmptySa(ApiType.Cloak, c));
        }
        if (cj.has("rooms")) for (String s : strings(cj, "rooms")) c.unlockRoom(c.getController(), CardStateName.smartValueOf(s));
        if (cj.has("level")) c.setClassLevel(cj.get("level").getAsInt());
        if (cj.has("renowned")) c.setRenowned(true);
        if (cj.has("solved")) c.setSolved(true);
        if (cj.has("suspected")) c.setSuspected(true);
        if (cj.has("monstrous")) c.setMonstrous(true);
        if (cj.has("harnessed")) c.setHarnessed(true);
        if (cj.has("phased")) c.setPhasedOut(all.get(cj.get("phased").getAsInt()));
        if (cj.has("ring")) { c.setRingBearer(true); c.getController().setRingBearer(c); }
        if (cj.has("c")) putCounters(c, cj.getAsJsonObject("c"));
        if (cj.has("color")) c.setChosenColors(strings(cj, "color"));
        if (cj.has("type")) c.setChosenType(cj.get("type").getAsString());
        if (cj.has("type2")) c.setChosenType2(cj.get("type2").getAsString());
        if (cj.has("player")) c.setChosenPlayer(all.get(cj.get("player").getAsInt()));
        if (cj.has("number")) c.setChosenNumber(cj.get("number").getAsInt());
        if (cj.has("mode")) c.setChosenMode(cj.get("mode").getAsString());
        if (cj.has("named")) for (String s : strings(cj, "named")) c.addNamedCard(s);
        for (Card r : cards(cj, "mem", byId)) c.addRemembered(r);
        if (cj.has("memPlayers")) for (JsonElement e : cj.getAsJsonArray("memPlayers")) c.addRemembered(all.get(e.getAsInt()));
        for (Card r : cards(cj, "imprint", byId)) c.addImprintedCard(r);
        List<Card> chosen = cards(cj, "chosen", byId);
        if (!chosen.isEmpty()) c.setChosenCards(new CardCollection(chosen));
        if (cj.has("foretold")) { c.setForetold(true); c.turnFaceDown(true); c.addMayLookFaceDownExile(c.getOwner()); }
        if (cj.has("plotted")) c.setPlotted(true);
        if (cj.has("adventure")) onAdventure(c);
        Card with = cj.has("with") ? byId.get(cj.get("with").getAsInt()) : null;
        if (with != null && !cj.has("adventure")) {
            with.addExiledCard(c);
            c.setExiledWith(with);
            c.setExiledBy(with.getController());
            if (with != c) until(game, with, c);
        }
    }

    /** As GameState does it: the card may be cast from exile. */
    private static void onAdventure(Card c) {
        SpellAbility sa = forge.game.ability.AbilityFactory.getAbility("DB$ Effect | RememberObjects$ Self | StaticAbilities$ Play | ForgetOnMoved$ Exile"
                + " | Duration$ Permanent | ConditionDefined$ Self | ConditionPresent$ Card.!copiedSpell", c);
        sa.setSVar("Play", "Mode$ Continuous | MayPlay$ True | EffectZone$ Command | Affected$ Card.IsRemembered+nonAdventure"
                + " | AffectedZone$ Exile | Description$ You may cast the card.");
        sa.setActivatingPlayer(c.getOwner());
        sa.resolve();
        c.setExiledWith(c);
        c.setExiledBy(c.getController());
    }

    /** Banishing Light: "exile ... until this leaves the battlefield". The card comes back from where it was taken. */
    private static void until(Game game, Card host, Card exiled) {
        if (!host.isInPlay()) return;
        String how = host.getSVars().values().stream().filter(s -> s.contains("UntilHostLeavesPlay")).findFirst().orElse(null);
        if (how == null) return;
        ZoneType back = Arrays.stream(how.split("\\|")).map(String::trim).filter(s -> s.startsWith("Origin$"))
                .anyMatch(s -> s.contains("Hand")) ? ZoneType.Hand : ZoneType.Battlefield;
        host.addUntilLeavesBattlefield(exiled);
        host.addLeavesPlayCommand(() -> {
            Card now = game.getCardState(exiled, null);
            if (now != null && now.isInZone(ZoneType.Exile)) game.getAction().moveTo(back, now, 0, null, forge.game.ability.AbilityKey.newMap());
        });
    }
}
