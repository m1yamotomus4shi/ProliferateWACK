// Proliferate fork: the AIs talk at the table and keep their word (docs/TABLE-TALK.md). GPL-3.0-or-later; see NOTICE.md.
package mtgar.bridge;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.WeakHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import com.google.common.eventbus.Subscribe;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import forge.ai.SmartAi;
import forge.game.Game;
import forge.game.GameRules;
import forge.game.card.Card;
import forge.game.event.*;
import forge.game.player.Player;
import forge.game.player.PlayerView;
import forge.game.zone.ZoneType;

/**
 * What the AI seats say in the chat, and what comes of it. No service and no language model: a message is read for what it wants
 * (a truce, somebody to go after, a question, a greeting; English and Spanish), each AI answers in its own temper, and a deal is
 * real: SmartAi.politics asks here whom that seat spares and whom it goes after. A word given is kept until its turn; it ends
 * early only when the other side attacks, or calls it off.
 *
 * The AIs know what everybody at the table knows (life, boards, number of cards in hand), and never tell what they hold.
 * Everything runs on one thread of its own; the game's thread only drops off a few numbers (Seen) and reads the deals.
 */
final class TableTalk {
    /** Where a line goes: the room's chat (OnlineHost) or this table alone (AppServer.SoloChat). */
    interface Out {
        /** to: null = everybody, else only that person reads it. */
        void say(String ai, String text, String to);
        /** For one person's table (view): who the AIs are, and the deals this person has with them. */
        void table(String person, JsonObject talk);
    }

    private record Deal(String ai, String with, boolean truce, String about, int until) { }
    /** What somebody was asked and may answer with a yes: a truce, or to go after "about" together. with = null: anybody. */
    private record Offer(String ai, String with, boolean truce, String about, long at) { }
    /** One player as the whole table sees them. */
    record Standing(String name, int life, double strength) { }
    record Seen(int turn, String active, List<Standing> alive) { }

    enum Temper { WARM, SLY, HOT, CAREFUL }

    private static final class Mind {
        final Temper temper;
        final Map<String, Double> grudge = new HashMap<>();   // how much this one was hurt lately, by whom
        boolean worried;       // has said that its life is low
        long spoke;
        Mind(Temper t) { temper = t; }
    }

    private static final Map<GameRules, TableTalk> AT = Collections.synchronizedMap(new WeakHashMap<>());
    static { SmartAi.politics = TableTalk::politics; }

    static final int GRUDGE = 60, TARGET = 1000;
    private static final long OFFER_MS = 180_000, QUIET_MS = Long.getLong("mtgar.talkQuietMs", 16_000);

    private final Out out;
    private final Map<String, Mind> minds = new LinkedHashMap<>();
    private final List<String> people;
    private final List<Deal> deals = new ArrayList<>();   // guarded by itself: the game's thread reads it
    private final List<Offer> offers = new ArrayList<>();
    private final Random random;
    private final ScheduledExecutorService own = Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "table-talk"); t.setDaemon(true); return t; });
    volatile Seen seen = new Seen(0, "", List.of());
    private volatile java.util.function.Supplier<String> how = () -> "on";   // "on" | "answers" | "off" (SmartStops.aiTalk)
    private volatile boolean over;
    volatile boolean bound;
    private final Map<String, Integer> said = new HashMap<>();   // which variant of a line was used last
    private long lastLine, lastPlan;
    private int lastPlanTurn = -99;
    /** Tests: answers at once. */
    final double speed;

    TableTalk(List<String> ais, List<String> people, Out out) { this(ais, people, out, new Random(), 1); }

    TableTalk(List<String> ais, List<String> people, Out out, Random random, double speed) {
        this.out = out;
        this.people = List.copyOf(people);
        this.random = random;
        this.speed = speed;
        for (String a : ais) minds.put(a, new Mind(Temper.values()[random.nextInt(Temper.values().length)]));
    }

    // ------------------------------------------------------------------ the game's side

    /** SmartAi.politics: called on the game's thread, often, also for the look-ahead's copies of the game (they share its rules). */
    private static int politics(Player ai, Player rival) {
        TableTalk t = AT.get(ai.getGame().getRules());
        if (t == null || t.over) return 0;
        List<String> left = new ArrayList<>();
        for (Player p : ai.getOpponents()) left.add(p.getName());
        return t.wants(ai.getName(), rival.getName(), left);
    }

    /** left: the rivals of that AI who are still in. */
    int wants(String ai, String rival, List<String> left) {
        synchronized (deals) {
            boolean spare = false, others = false, target = false;
            for (Deal d : deals) if (d.ai.equals(ai)) {
                if (d.truce && d.with.equals(rival)) spare = true;
                if (!d.truce && d.about.equals(rival)) target = true;
            }
            if (spare) {   // with nobody else left to attack there is no more truce to keep
                for (String o : left) others |= !o.equals(rival) && deals.stream().noneMatch(d -> d.truce && d.ai.equals(ai) && d.with.equals(o));
                return others ? SmartAi.SPARE : 0;
            }
            Mind m = minds.get(ai);
            return target ? TARGET : m != null && m.grudge.getOrDefault(rival, 0.0) >= 6 ? GRUDGE : 0;
        }
    }

    /** A new game (or a rematch) begins. */
    void bind(Game game, java.util.function.Supplier<String> how) {
        AT.values().remove(this);
        AT.put(game.getRules(), this);
        this.game = new java.lang.ref.WeakReference<>(game);
        if (how != null) this.how = how;
        over = false;
        bound = true;
        synchronized (deals) { deals.clear(); for (Mind m : minds.values()) { m.grudge.clear(); m.worried = false; } }
        seen = look(game);
        run(() -> { offers.clear(); lastPlanTurn = -99; for (String p : people) tellDeals(p); });
    }

    void close() { over = true; AT.values().remove(this); own.shutdownNow(); }

    private static Seen look(Game g) {
        List<Standing> all = new ArrayList<>();
        for (Player p : g.getPlayers()) {
            if (p.hasLost()) continue;
            double s = p.getLife() / 4.0 + p.getCardsIn(ZoneType.Hand).size() * 1.5;
            for (Card c : p.getCardsIn(ZoneType.Battlefield)) s += c.isLand() ? 1 : 1 + c.getCMC() * 0.8 + (c.isCreature() ? Math.max(0, c.getNetPower()) * 0.8 : 0);
            all.add(new Standing(p.getName(), p.getLife(), s));
        }
        Player t = g.getPhaseHandler().getPlayerTurn();
        return new Seen(g.getPhaseHandler().getTurn(), t == null ? "" : t.getName(), List.copyOf(all));
    }

    @Subscribe
    public void onGameEvent(GameEvent event) {
        if (over) return;
        try {
            if (event instanceof GameEventTurnBegan e && e.turnOwner() != null) {
                Game g = game();
                if (g == null) return;
                Seen before = seen, now = look(g);
                seen = now;
                String active = e.turnOwner().getName();
                run(() -> turn(before, now, active));
            } else if (event instanceof GameEventPlayerDamaged e && e.target() != null && e.source() != null && e.source().getController() != null) {
                String to = e.target().getName(), by = e.source().getController().getName();
                int n = e.amount();
                if (!to.equals(by) && minds.containsKey(to)) run(() -> hurt(to, by, n));
            } else if (event instanceof GameEventAttackersDeclared e && e.player() != null) {
                String by = e.player().getName();
                for (var d : e.attackersMap().keySet()) if (d instanceof PlayerView p && minds.containsKey(p.getName())) { String ai = p.getName(); run(() -> attacked(ai, by)); }
            } else if (event instanceof GameEventSpellAbilityCast e && e.sa() != null && e.sa().isSpell() && e.si() != null && e.si().getActivatingPlayer() != null) {
                var c = e.sa().getHostCard();
                if (c != null && c.isCommander()) { String by = e.si().getActivatingPlayer().getName(), name = c.getName().replaceAll(",.*", ""); run(() -> commander(by, name)); }
            } else if (event instanceof GameEventGameOutcome) {
                Game g = game();
                String won = g == null || g.getOutcome() == null || g.getOutcome().getWinningLobbyPlayer() == null ? "" : g.getOutcome().getWinningLobbyPlayer().getName();
                run(() -> end(won));
            }
        } catch (RuntimeException x) {
            System.err.println("[talk] an event was left out: " + x);
        }
    }

    private volatile java.lang.ref.WeakReference<Game> game = new java.lang.ref.WeakReference<>(null);
    private Game game() { return game.get(); }

    /** False until a game with these players runs (never for teams: there the sides are set). */
    boolean bound() { return bound; }
    List<String> ais() { return List.copyOf(minds.keySet()); }

    /** Somebody shares a side with somebody else (Two-Headed Giant, Archenemy): no deals across the table. */
    static boolean teams(Game g) {
        java.util.Set<Integer> sides = new java.util.HashSet<>();
        for (Player p : g.getRegisteredPlayers()) if (p.getTeam() >= 0 && !sides.add(p.getTeam())) return true;
        return false;
    }

    // ------------------------------------------------------------------ what the AIs notice

    private boolean chatty() { return "on".equals(how.get()); }
    private boolean mute() { return "off".equals(how.get()); }
    private boolean chance(double p) { return random.nextDouble() < p; }
    private Standing standing(String name) { for (Standing s : seen.alive) if (s.name.equals(name)) return s; return null; }
    private boolean alive(String name) { return seen.alive.isEmpty() || standing(name) != null; }
    private List<String> aisLeft() { List<String> l = new ArrayList<>(); for (String a : minds.keySet()) if (alive(a)) l.add(a); return l; }
    private String anyAi() { List<String> l = aisLeft(); return l.isEmpty() ? null : l.get(random.nextInt(l.size())); }
    private boolean quiet() { return System.currentTimeMillis() - lastLine < QUIET_MS * speed; }
    private int round() { return Math.max(2, seen.alive.size()); }

    private void turn(Seen before, Seen now, String active) {
        for (Standing s : before.alive) if (now.alive.stream().noneMatch(x -> x.name.equals(s.name))) gone(s.name);
        // deals run out at the start of their turn
        List<Deal> ended = new ArrayList<>();
        synchronized (deals) {
            deals.removeIf(d -> { boolean out = now.turn >= d.until; if (out && d.truce && alive(d.ai) && alive(d.with)) ended.add(d); return out; });
            if (minds.get(active) != null) minds.get(active).grudge.replaceAll((k, v) -> v / 2);   // it cools down
        }
        for (Deal d : ended) { if (!mute()) line(d.ai, "truceOver", d.with, d.with); tellDeals(d.with); }
        if (now.turn == 1 && chatty()) {
            String a = anyAi();
            if (a != null) { line(a, "start", null); for (String b : aisLeft()) if (!b.equals(a) && chance(0.4)) { line(b, "startToo", null); break; } }
            return;
        }
        if (!chatty() || !minds.containsKey(active) || quiet() || now.turn < 3) return;
        Standing me = standing(active);
        if (me == null || now.alive.size() < 3) return;
        Standing top = strongest(active);
        double mean = now.alive.stream().filter(s -> !s.name.equals(top.name)).mapToDouble(Standing::strength).average().orElse(1);
        if (top.strength > mean * 1.35 && now.turn >= lastPlanTurn + 2 * round() && chance(0.6) && !truce(active, top.name)) {
            lastPlanTurn = now.turn;
            List<String> friends = new ArrayList<>();
            for (String p : people) if (!p.equals(top.name) && alive(p)) friends.add(p);
            if (friends.isEmpty()) { line(active, "leader", null, top.name); return; }
            String to = friends.get(random.nextInt(friends.size()));
            offers.removeIf(o -> o.ai.equals(active));
            offers.add(new Offer(active, to, false, top.name, System.currentTimeMillis()));
            line(active, "plan", to, top.name);
        } else if (chance(0.12)) line(active, "musing", null);
    }

    private Standing strongest(String not) {
        Standing best = null;
        for (Standing s : seen.alive) if (!s.name.equals(not) && (best == null || s.strength > best.strength)) best = s;
        return best;
    }

    private void gone(String name) {
        synchronized (deals) { deals.removeIf(d -> d.ai.equals(name) || d.with.equals(name) || name.equals(d.about)); }
        for (String p : people) tellDeals(p);
        if (!chatty()) return;
        if (minds.containsKey(name)) line(name, "out", null);
        else { String a = anyAi(); if (a != null && chance(0.8)) line(a, "farewell", null, name); }
    }

    private void hurt(String ai, String by, int n) {
        Mind m = minds.get(ai);
        synchronized (deals) { m.grudge.merge(by, (double) n, Double::sum); }
        Standing s = standing(ai);
        if (!chatty() || quiet()) return;
        if (n >= 7 && chance(0.6)) line(ai, "ouch", null, by);
        else if (!m.worried && s != null && s.life - n <= 12 && seen.alive.size() > 2 && !people.isEmpty()) {
            m.worried = true;
            offers.removeIf(o -> o.ai.equals(ai));
            offers.add(new Offer(ai, null, true, null, System.currentTimeMillis()));
            line(ai, "worried", null);
        }
    }

    /** by attacks this AI: a truce between them is over. */
    private void attacked(String ai, String by) {
        Deal broken = null;
        synchronized (deals) {
            for (Deal d : deals) if (d.truce && d.ai.equals(ai) && d.with.equals(by)) broken = d;
            if (broken == null) return;
            deals.remove(broken);
            minds.get(ai).grudge.merge(by, 25.0, Double::sum);
        }
        if (!mute()) line(ai, "broken", null, by);
        tellDeals(by);
    }

    private void commander(String by, String card) {
        if (!chatty() || quiet()) return;
        if (minds.containsKey(by)) { if (chance(0.35)) line(by, "myCommander", null, card); }
        else { String a = anyAi(); if (a != null && chance(0.3)) line(a, "yourCommander", null, card); }
    }

    private void end(String winner) {
        over = true;
        if (!chatty()) return;
        if (minds.containsKey(winner)) line(winner, "won", null);
        List<String> rest = new ArrayList<>(minds.keySet());
        rest.remove(winner);
        if (!rest.isEmpty()) line(rest.get(random.nextInt(rest.size())), "lost", null);
    }

    // ------------------------------------------------------------------ what people say

    private static Pattern p(String re) { return Pattern.compile(re); }
    private static final Pattern
        YES = p("^(yes|yeah|yep|yup|sure|ok|okay|deal|fine|agreed|of course|lets do it|im in|si|dale|vale|trato|claro|de acuerdo|hecho|va|bueno|me apunto|acepto)\\b.*"),
        NO = p("^(no|nope|nah|never|not now|no thanks|nunca|jamas|paso|ni loco|ni loca)\\b.*"),
        OFF = p(".*\\b(call it off|deal is off|deals off|truce is over|no more truce|forget (our|the) (deal|truce)|se acabo (el trato|la tregua|la alianza)|rompo|olvida (el trato|la tregua)|cancela)\\b.*"),
        STILL = p(".*\\b((still|our|the|any) (have a |on )?(deal|truce|alliance)s?( still)? ?(on|good|valid|active)?|how long .*(deal|truce)|(sigue|seguimos|hasta cuando|tenemos|nuestro|nuestra) .*(trato|tregua|alianza)|(nuestro|nuestra) (trato|tregua|alianza))\\b.*"),
        TRUCE = p(".*\\b(truce|peace|allian(ce|ces)|ally|allies|team ?up|partners?|friends|non ?aggression|(dont|do not|stop|please dont|quit) (attack|attacking|hit|hitting|target|targeting|kill|killing) me|leave me (alone|be)|spare me|work together|join (me|forces)|tregua|paz|alianza|aliad[oa]s?|aliarnos|aliemonos|equipo|amig[oa]s|no me (ataques|mates|pegues|toques)|deja(me| de atacarme)( en paz)?|trabajemos juntos|juntos|pacto|(make|want|have) a deal|hagamos un trato|un trato)\\b.*"),
        TARGET_WORD = p("\\b(attack|kill|target|go after|going after|get|focus( on)?|hit|take down|take out|gang up on|stop|destroy|beat|crush|finish|eliminate|against|deal with|get rid of|fight|ataca|atacar|ataquemos|atacamos|ataquen|mata|matar|matemos|contra|a por|elimina|eliminar|eliminemos|acaba con|acabar con|acabemos con|derrota|derrotar|derrotemos|vence|vencer|pega|pegale|dale a|vayan por|ve por|vamos por|vamos a por|para a|detener|deten|frena|frenar)\\b"),
        THREAT = p(".*\\b(who.*(winning|threat|strongest|scariest|ahead|dangerous|leader|worst)|biggest threat|quien.*(gana|ganando|amenaza|peligros|fuerte|adelante|lider))\\b.*"),
        HAND = p(".*\\b((what|whats|show|tell).*(hand|holding|got|have)|que tienes|tu mano|muestra.*mano|ensena.*mano)\\b.*"),
        HURRY = p(".*\\b(hurry|faster|so slow|too slow|come on|waiting|apurate|rapido|lent[oa]|date prisa|apura)\\b.*"),
        HELLO = p("^(hi|hello|hey|hiya|yo|good (morning|evening|afternoon)|hola|buenas|buenos dias|que tal|saludos)\\b.*"),
        LUCK = p(".*\\b(good luck|have fun|gl|hf|glhf|suerte|que se diviertan|divertirse)\\b.*"),
        GG = p(".*\\b(gg|good game|well played|wp|buen juego|bien jugado|buena partida|good job)\\b.*"),
        NICE = p(".*\\b(nice|great|awesome|cool|good play|love|amazing|clever|smart|genial|buena jugada|excelente|increible|inteligente|bien hecho|te quiero)\\b.*"),
        THANKS = p(".*\\b(thanks|thank you|thx|ty|gracias)\\b.*"),
        SORRY = p(".*\\b(sorry|my bad|apologi[sz]e|perdon|lo siento|disculpa|perdona)\\b.*"),
        RUDE = p(".*\\b(stupid|idiot|dumb|suck|sucks|noob|loser|trash|hate you|shut up|cheater|cheat|worst|useless|tont[oa]|idiota|estupid[oa]|basura|malisim[oa]|callate|tramposo|tramposa|trampa|te odio|inutil|manco|manca)\\b.*"),
        LAUGH = p(".*\\b(ha(ha)+|lol|lmao|rofl|ja(ja)+|je(je)+|xd)\\b.*"),
        HOW = p(".*\\b(how are you|hows it going|how do you do|who are you|are you (a )?(bot|human|real|ai|robot)|como estas|como te va|quien eres|eres (un |una )?(bot|humano|humana|real|ia|robot))\\b.*"),
        WHY = p("^(why|por que|porque)\\b.*");

    static String plain(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT)
                .replaceAll("['’`´]", "").replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    /** Where a name stands in the text (-1 = nowhere): the whole name, or its first word when no other player has it too. */
    private int find(String text, String name) {
        String n = plain(name), first = n.contains(" ") ? n.substring(0, n.indexOf(' ')) : n;
        int i = (" " + text + " ").indexOf(" " + n + " ");
        if (i >= 0 || first.length() < 3) return i;
        for (String o : everybody()) if (!o.equals(name) && (" " + plain(o) + " ").contains(" " + first + " ")) return -1;
        return (" " + text + " ").indexOf(" " + first + " ");
    }

    private List<String> everybody() { List<String> l = new ArrayList<>(minds.keySet()); l.addAll(people); return l; }

    boolean isAi(String name) { return minds.containsKey(name); }

    /** Somebody at the table wrote something: from = their name in the game, to = the only one who reads it (null = everybody). */
    void heard(String from, String text, String to) {
        if (!bound) return;
        if (over && to == null && !GG.matcher(plain(text)).matches() || to != null && !minds.containsKey(to)) return;
        run(() -> { if (!mute()) answer(from, plain(text), to); });
    }

    private void answer(String from, String text, String to) {
        // whom it is for, and whom it is about: "Bram, let's kill Ann"
        var w = TARGET_WORD.matcher(text);
        int verb = w.find() ? w.start() : -1;
        String named = null, about = null;
        int namedAt = Integer.MAX_VALUE, aboutAt = Integer.MAX_VALUE;
        for (String n : everybody()) {
            int at = find(text, n);
            if (at < 0 || n.equals(from)) continue;
            if (verb >= 0 && at > verb && !n.equals(to)) { if (at < aboutAt) { about = n; aboutAt = at; } }
            else if (minds.containsKey(n) && at < namedAt) { named = n; namedAt = at; }
        }
        boolean mine = to != null || named != null;   // said to an AI, not into the room
        String ai = to != null ? to : named;
        final String victim = about;
        Offer o = offer(from, ai, text);
        if (o != null) { reply(o, from, YES.matcher(text).matches(), to); return; }
        if (ai == null) {
            List<String> could = aisLeft();
            could.remove(victim);
            if (could.isEmpty()) return;
            ai = could.get(random.nextInt(could.size()));
        }
        if (!alive(ai)) { if (mine) line(ai, "imOut", to == null ? null : from); return; }
        String back = to == null ? null : from;
        boolean alone = people.size() < 2;   // nobody else it could be for
        if (OFF.matcher(text).matches()) { if (mine || alone) callOff(ai, from, back); return; }
        boolean truce = TRUCE.matcher(text).matches();
        if (victim != null && (!truce || !text.contains(" me "))) {
            if (truce) { if (truceWith(ai, from, back, false)) target(ai, from, victim, back); return; }
            if (mine) { target(ai, from, victim, back); return; }
            boolean any = false;
            for (String a : aisLeft()) if (!a.equals(victim) && (!any || chance(0.5))) { target(a, from, victim, null); any = true; }
            return;
        }
        if (STILL.matcher(text).matches() && deal(ai, from) != null) { status(ai, from, back); return; }
        if (truce) { truceWith(ai, from, back, true); return; }
        String key = THREAT.matcher(text).matches() ? "threat" : HAND.matcher(text).matches() ? "hand" : HOW.matcher(text).matches() ? "how"
                : RUDE.matcher(text).matches() ? "rude" : SORRY.matcher(text).matches() ? "sorry" : THANKS.matcher(text).matches() ? "thanks"
                : GG.matcher(text).matches() ? "gg" : LUCK.matcher(text).matches() ? "luck" : HELLO.matcher(text).matches() ? "hello"
                : LAUGH.matcher(text).matches() ? "laugh" : NICE.matcher(text).matches() ? "nice" : HURRY.matcher(text).matches() ? "hurry" : WHY.matcher(text).matches() ? "why" : "";
        if (key.equals("threat") && (mine || alone || chance(0.7))) {
            Standing top = strongest(ai);
            if (top != null) line(ai, top.name.equals(from) ? "threatYou" : "threat", back, top.name);
        } else if (key.equals("sorry") && (mine || alone)) {
            synchronized (deals) { minds.get(ai).grudge.remove(from); }
            line(ai, "sorry", back, from);
        } else if (!key.isEmpty()) { if (mine || alone || chance(key.equals("hello") || key.equals("gg") || key.equals("luck") ? 0.8 : 0.25)) line(ai, key, back, from); }
        else if (mine || alone && chance(0.7)) line(ai, "what", back);
    }

    /** An open question of an AI that this message answers with yes or no. */
    private Offer offer(String from, String ai, String text) {
        long now = System.currentTimeMillis();
        offers.removeIf(o -> now - o.at > OFFER_MS || !alive(o.ai));
        if (!YES.matcher(text).matches() && !NO.matcher(text).matches()) return null;
        for (int i = offers.size() - 1; i >= 0; i--) {
            Offer o = offers.get(i);
            if ((o.with == null || o.with.equals(from)) && (ai == null || o.ai.equals(ai))) return o;
        }
        return null;
    }

    private void reply(Offer o, String from, boolean yes, String to) {
        offers.remove(o);
        String back = to == null && o.with == null ? null : from;   // it asked in private: it answers in private
        if (!yes) { line(o.ai, "asYouLike", back); return; }
        if (o.truce) promise(o.ai, from, true, null, back);
        else if (alive(o.about)) promise(o.ai, from, false, o.about, back);
        else line(o.ai, "asYouLike", back);
    }

    private Deal deal(String ai, String with) {
        synchronized (deals) { for (Deal d : deals) if (d.ai.equals(ai) && d.with.equals(with)) return d; }
        return null;
    }
    private boolean truce(String ai, String with) { synchronized (deals) { return deals.stream().anyMatch(d -> d.truce && d.ai.equals(ai) && d.with.equals(with)); } }

    private void status(String ai, String from, String back) {
        synchronized (deals) {
            for (Deal d : deals) if (d.ai.equals(ai) && d.with.equals(from)) {
                if (d.truce) line(ai, "stillTruce", back, "" + d.until); else line(ai, "stillTarget", back, d.about, "" + d.until);
            }
        }
    }

    private void callOff(String ai, String from, String back) {
        boolean had;
        synchronized (deals) { had = deals.removeIf(d -> d.ai.equals(ai) && d.with.equals(from)); }
        line(ai, had ? "calledOff" : "noDeal", back);
        tellDeals(from);
    }

    /** They want a truce with this AI. True = there is one now. */
    private boolean truceWith(String ai, String from, String back, boolean say) {
        if (truce(ai, from)) { if (say) status(ai, from, back); return true; }
        Mind m = minds.get(ai);
        List<String> rivals = new ArrayList<>();
        for (Standing s : seen.alive) if (!s.name.equals(ai)) rivals.add(s.name);
        if (rivals.size() < 2) { line(ai, "justUs", back); return false; }
        if (rivals.stream().noneMatch(r -> !r.equals(from) && !truce(ai, r))) { line(ai, "enoughDeals", back); return false; }
        Standing me = standing(ai), you = standing(from);
        double mean = seen.alive.stream().filter(s -> !s.name.equals(from)).mapToDouble(Standing::strength).average().orElse(1);
        double grudge;
        synchronized (deals) { grudge = m.grudge.getOrDefault(from, 0.0); }
        if (you != null && me != null && you.strength > mean * 1.6 && seen.turn > 6) { line(ai, "tooStrong", back, from); return false; }
        if (grudge >= 20 || grudge >= 6 && chance(0.6)) { line(ai, "grudge", back, from); return false; }
        double yes = switch (m.temper) { case WARM -> 0.95; case CAREFUL -> 0.9; case SLY -> 0.8; case HOT -> 0.65; };
        if (me != null && me.life < 15) yes += 0.2;
        if (!chance(yes)) { line(ai, "noTruce", back); return false; }
        return promise(ai, from, true, null, back);
    }

    private void target(String ai, String from, String victim, String back) {
        if (victim.equals(ai)) { line(ai, "onMe", back); return; }
        if (!alive(victim)) { line(ai, "alreadyOut", back, victim); return; }
        if (truce(ai, victim)) { line(ai, "myAlly", back, victim); return; }
        Standing v = standing(victim), me = standing(ai);
        double mean = seen.alive.stream().mapToDouble(Standing::strength).average().orElse(1);
        double yes = switch (minds.get(ai).temper) { case HOT -> 0.95; case SLY -> 0.85; case WARM -> 0.75; case CAREFUL -> 0.65; };
        if (v != null && v.strength > mean * 1.15) yes += 0.3; else if (v != null && me != null && v.strength < mean * 0.6) yes -= 0.35;
        if (!chance(yes)) { line(ai, "noTarget", back, victim); return; }
        promise(ai, from, false, victim, back);
    }

    private boolean promise(String ai, String with, boolean truce, String about, String back) {
        int until = Math.max(1, seen.turn) + 2 * round() + 1;
        synchronized (deals) {
            deals.removeIf(d -> d.ai.equals(ai) && (d.truce == truce && (truce ? d.with.equals(with) : true)));   // one rival at a time
            deals.add(new Deal(ai, with, truce, about, until));
        }
        if (truce) line(ai, "truce", back, with, "" + until); else line(ai, "target", back, about, "" + until);
        tellDeals(with);
        return true;
    }

    /** The deals this person has now. */
    JsonArray dealsOf(String person) {
        JsonArray a = new JsonArray();
        synchronized (deals) {
            for (Deal d : deals) if (d.with.equals(person)) {
                JsonObject o = new JsonObject();
                o.addProperty("with", d.ai);
                o.addProperty("kind", d.truce ? "truce" : "target");
                if (d.about != null) o.addProperty("about", d.about);
                o.addProperty("until", d.until);
                a.add(o);
            }
        }
        return a;
    }
    private void tellDeals(String person) { if (people.contains(person)) out.table(person, view(person)); }

    /** {"type":"talk","ais":["Aria"],"deals":[{"with":"Aria","kind":"truce"|"target","about"?,"until":9}]} */
    JsonObject view(String person) {
        JsonObject o = new JsonObject();
        o.addProperty("type", "talk");
        JsonArray a = new JsonArray();
        minds.keySet().forEach(a::add);
        o.add("ais", a);
        o.add("deals", dealsOf(person));
        return o;
    }

    // ------------------------------------------------------------------ whispers

    /** to = null: nobody here has that name. */
    record Whisper(String to, String text) { }
    private static final Pattern WHISPER = Pattern.compile("^/(?:whisper|w|tell|msg|susurrar|susurro|s)(?:\\s+(.*))?$", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    /** "/w Aria truce?" -> Aria, "truce?"; null = not a whisper. Names may have spaces; capitals and accents don't matter. */
    static Whisper whisper(String text, List<String> names) {
        var m = WHISPER.matcher(text.trim());
        if (!m.matches()) return null;
        String rest = m.group(1) == null ? "" : m.group(1).trim();
        if (rest.startsWith("@")) rest = rest.substring(1);
        String best = null;
        for (String n : names) if (starts(rest, n) && (best == null || n.length() > best.length())) best = n;
        if (best != null) return new Whisper(best, rest.substring(best.length()).replaceFirst("^[\\s:,]+", ""));
        String first = rest.replaceFirst("[\\s:,].*$", "");   // the first word of a longer name, or how it begins, when only one fits
        List<String> fit = new ArrayList<>();
        if (plain(first).length() >= 2) for (String n : names) if (plain(n).startsWith(plain(first))) fit.add(n);
        return fit.size() == 1 ? new Whisper(fit.get(0), rest.substring(first.length()).replaceFirst("^[\\s:,]+", "")) : new Whisper(null, rest);
    }

    private static boolean starts(String rest, String name) {
        if (rest.length() < name.length() || !plain(rest.substring(0, name.length())).equals(plain(name))) return false;
        return rest.length() == name.length() || !Character.isLetterOrDigit(rest.charAt(name.length()));
    }

    // ------------------------------------------------------------------ saying it

    private void run(Runnable r) {
        try { own.execute(() -> { try { r.run(); } catch (RuntimeException e) { System.err.println("[talk] " + e); } }); }
        catch (java.util.concurrent.RejectedExecutionException e) { /* the table is closed */ }
    }

    /** Says one of the lines of that kind after the time it takes to type it. %1, %2: names and turns. */
    private void line(String ai, String key, String to, String... with) {
        List<String> all = LINES.get(key);
        int i = said.merge(key, 1 + (all.size() > 1 ? random.nextInt(all.size() - 1) : 0), Integer::sum) % all.size();
        String t = all.get(i);
        for (int k = 0; k < with.length; k++) t = t.replace("%" + (k + 1), with[k]);
        long now = System.currentTimeMillis(), at = Math.max(now, lastPlan) + Math.round((700 + random.nextInt(900) + 32L * t.length()) * speed);
        lastPlan = lastLine = at;   // one after the other
        String text = t;
        try { own.schedule(() -> out.say(ai, text, to), at - now, TimeUnit.MILLISECONDS); } catch (java.util.concurrent.RejectedExecutionException e) { /* closed */ }
    }

    /** Every line has its Spanish one in web/app/assets/lang/es/app.txt (test talkLines). */
    static final Map<String, List<String>> LINES = new LinkedHashMap<>();
    private static void l(String key, String... lines) { LINES.put(key, List.of(lines)); }
    static {
        l("start", "Good luck, everyone.", "Let's see who shuffled well today.", "I have a good feeling about this hand.", "Hello! No hard feelings later, all right?");
        l("startToo", "Good luck! You'll need it.", "Hello, hello. May the best deck win.", "I'm open to deals. Just saying.");
        l("musing", "I could use a little luck here.", "It's awfully quiet at this table.", "Somebody is planning something. I can feel it.", "Is anybody watching the board, or only their own hand?", "I'm not the one you should worry about.", "Deals are welcome. I keep my word.");
        l("leader", "%1 is running away with this game.", "Has anybody looked at %1's board lately?");
        l("plan", "%1 is getting out of hand. I go after them if you do too. Deal?", "Between us: %1 wins this if nobody does anything. Shall we go after them together?", "I think %1 is the problem here. Are you with me?");
        l("ouch", "Ouch! I'll remember that, %1.", "That hurt, %1. My turn will come.", "All right, %1. If that's how you want it.");
        l("worried", "I could use a truce. Anybody?", "I'm in trouble here. Who wants a truce?");
        l("broken", "We had a truce, %1! Not any more.", "So much for your word, %1.");
        l("truceOver", "Our truce is over, %1. It was nice while it lasted.", "That was the truce, %1. Now everybody for themselves.");
        l("myCommander", "Say hello to %1.", "Time for %1 to join us.");
        l("yourCommander", "Oh no. %1.", "I hoped I wouldn't see %1 today.", "There's %1. I'd keep an eye on that.");
        l("out", "That's me out. Good game!", "I'm done. Finish it well!", "Well, that was that. I'll be watching.");
        l("farewell", "Goodbye, %1. Well played.", "One less. Sorry, %1.");
        l("won", "Good game! That was close.", "Good game, everyone. Again?");
        l("lost", "Good game! I want a rematch.", "Well played. Next time it's mine.");
        l("truce", "Deal, %1. I won't attack you until turn %2.", "All right, %1: a truce until turn %2. I keep my word.", "Fine by me, %1. No attacks on you until turn %2.");
        l("target", "I'm in. I go after %1 until turn %2.", "Good idea. %1 is my target until turn %2.", "Deal: %1 it is, until turn %2.");
        l("noTruce", "Not now. Maybe later.", "No, thank you. I like my options open.", "What would I get out of that?");
        l("noTarget", "%1? I have other worries.", "I don't think %1 is the problem.", "No. I leave %1 alone for now.");
        l("tooStrong", "With that board, %1? You're the one we should be stopping.", "A truce with the leader? No thanks, %1.");
        l("grudge", "After what you did to me, %1? No.", "You hit me first, %1. Let me get even, then we'll talk.");
        l("justUs", "It's just the two of us now. No truce.", "There's nobody else left to fight!");
        l("enoughDeals", "I can't have peace with everybody. I have to attack someone.");
        l("onMe", "You want me to attack myself?", "Nice try. I'm on my own side.");
        l("alreadyOut", "%1 is already out.");
        l("myAlly", "I gave %1 my word. No.", "%1 and I have a truce.");
        l("stillTruce", "Yes, our truce holds until turn %1.", "I haven't forgotten: a truce until turn %1.");
        l("stillTarget", "Yes. I'm after %1 until turn %2.");
        l("calledOff", "As you wish. Our deal is off.", "All right. Then watch your back.");
        l("noDeal", "We don't have a deal.");
        l("asYouLike", "As you like.", "Suit yourself.", "Your call.");
        l("threat", "I'd watch %1.", "Right now? %1.", "%1 worries me the most.");
        l("threatYou", "Honestly? You.", "You are. That's why everybody is looking at you.");
        l("hand", "Nice try. My cards are my business.", "Wouldn't you like to know?", "Seven copies of nothing. Trust me.");
        l("how", "I'm one of the AIs. I shuffle fast and I hold grudges.", "Fine, as long as nobody attacks me.", "Better than my last opening hand.");
        l("rude", "Let's see who laughs at the end, %1.", "Noted, %1. So is your life total.", "Is that all you've got, %1?");
        l("sorry", "Forgiven, %1. This once.", "It's all right, %1. It's only a game.");
        l("thanks", "Any time.", "Don't mention it. Remember it when you attack.");
        l("gg", "Good game!", "Well played, %1.");
        l("luck", "Good luck to you too!", "Thanks! Have fun.");
        l("hello", "Hello, %1!", "Hi, %1. Friend or foe?");
        l("laugh", "I'm glad somebody is having fun.", "Laugh while you can.");
        l("nice", "Thank you! I've practiced.", "Flattery helps. A little.");
        l("hurry", "Good things take time.", "I'm thinking! Well, something like it.");
        l("why", "I have my reasons.", "Because it seemed like a good idea.");
        l("what", "Make me an offer: a truce, or somebody to go after together.", "I only talk business: a truce, or a common enemy?", "Hm. What do you want from me: peace, or help against somebody?");
        l("imOut", "I'm out of this game. I only watch now.");
    }
}
