// Copyright (C) 2026 Smiles. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * The Deck Builder asked for everything at once while nothing is worked out yet: the page getting ready, two builds, a suggestion and a swap.
 * On Dec 24, 2026 two of them waited for each other for ever. java ... mtgar.bridge.BuilderStartTests BRIDGE_DIR [rounds]
 */
final class BuilderStartTests {
    private BuilderStartTests() {}
    private static BracketAnalyzer.Data data;

    private static JsonObject o(String s) { return JsonParser.parseString(s.replace('\'', '"')).getAsJsonObject(); }

    /** As right after the start: the card list is there, nothing else. */
    private static void forget() throws Exception {
        for (String n : List.of("STYLE", "HITS", "WANTS", "RARE")) { Field f = BuilderPool.class.getDeclaredField(n); f.setAccessible(true); ((Map<?, ?>) f.get(null)).clear(); }
        for (String n : List.of("known", "asks", "usual", "types", "byName")) { Field f = BuilderPool.class.getDeclaredField(n); f.setAccessible(true); f.set(null, null); }
        for (String n : List.of("all", "byCard")) { Field f = CommanderList.class.getDeclaredField(n); f.setAccessible(true); f.set(null, null); }
        for (String n : List.of("types", "leads")) { Field f = BuilderPage.class.getDeclaredField(n); f.setAccessible(true); f.set(null, null); }
    }

    /** The words BuilderSieve reads from a pattern: a card without them is never one the pattern finds. */
    private static void sieve() throws Exception {
        List<java.util.regex.Pattern> l = new java.util.ArrayList<>();
        Field f = BuilderPool.class.getDeclaredField("HITS");
        f.setAccessible(true);
        for (Object k : ((Map<?, ?>) f.get(null)).keySet()) if (!k.toString().startsWith("tribe:") && !k.toString().startsWith("creatures")) l.add(java.util.regex.Pattern.compile(k.toString(), java.util.regex.Pattern.CASE_INSENSITIVE));
        for (OptimizerStyles.Style s : BuilderStyles.ALL) if (s.card() != null) l.add(s.card());
        for (String n : List.of("ALSO", "NOT")) { f = BuilderPool.class.getDeclaredField(n); f.setAccessible(true); for (Object p : ((Map<?, ?>) f.get(null)).values()) l.add((java.util.regex.Pattern) p); }
        List<BuilderPool.Card> all = BuilderPool.cards();
        java.util.concurrent.atomic.AtomicInteger wrong = new java.util.concurrent.atomic.AtomicInteger(), said = new java.util.concurrent.atomic.AtomicInteger();
        BuilderPool.each(l.size(), i -> {
            List<String> w = BuilderSieve.words(l.get(i));
            if (w == null) return;
            said.incrementAndGet();
            for (BuilderPool.Card c : all) if (!BuilderSieve.may(w, c.hay.toLowerCase(java.util.Locale.ROOT)) && l.get(i).matcher(c.hay).find()) { wrong.incrementAndGet(); System.out.println("passed over: " + c.name + " for " + l.get(i)); }
        });
        System.out.println(l.size() + " patterns, words known for " + said + ", cards passed over wrongly: " + wrong);
        String[][] t = { { "a|flying", null }, { "\\bflying\\b", "[flying]" }, { "tokens? you", "[token]" }, { "(?:dies|enters)", "[dies, enters]" }, { "(?:dies|enters)?", null }, { "(?!flying)x", null }, { "[Ff]lying", "[lying]" }, { "food{0,3}", "[foo]" }, { "\\+1/\\+1 counter", "[+1/+1 counter]" }, { "abc(?:x|yes)*", "[abc]" }, { "Elf|Elves", "[elf, elves]" } };
        for (String[] x : t) if (!String.valueOf(BuilderSieve.words(java.util.regex.Pattern.compile(x[0]))).equals(String.valueOf(x[1]))) { wrong.incrementAndGet(); System.out.println("words of " + x[0] + ": " + BuilderSieve.words(java.util.regex.Pattern.compile(x[0]))); }
        if (wrong.get() > 0 || said.get() < 100) { System.out.println("SOME FAILED"); System.exit(1); }
    }

    public static void main(String[] a) throws Exception {
        int rounds = a.length > 1 ? Integer.parseInt(a[1]) : 6;
        LiveTests.bridge = java.nio.file.Path.of(a[0]);
        LiveGame.initForge();
        data = OptimizerTests.data();
        BuilderPool.cards();
        for (int r = 1; r <= rounds; r++) {
            forget();
            List<Runnable> all = List.of(BuilderPool::warm,
                    () -> answer("commanders", "{'colours':'WU'}"),
                    () -> answer("types", "{'colours':'WU'}"),
                    () -> answer("build", "{'commander':'Krenko, Mob Boss','style':'tokens'}"),
                    () -> answer("build", "{'commander':'Meren of Clan Nel Toth'}"),
                    () -> answer("suggest", "{'colours':'BG'}"),
                    () -> answer("swap", "{'commander':'Krenko, Mob Boss','out':'Sol Ring','deck':{'Sol Ring':1}}"));
            CountDownLatch go = new CountDownLatch(1), done = new CountDownLatch(all.size());
            int late = r;
            for (int i = 0; i < all.size(); i++) {
                Runnable x = all.get(i);
                int wait = i * (late * 37 % 400);   // each round meets the getting ready at another moment
                Thread t = new Thread(() -> { try { go.await(); Thread.sleep(wait); x.run(); done.countDown(); } catch (Throwable e) { e.printStackTrace(); } }, "start-" + i);
                t.setDaemon(true);
                t.start();
            }
            long t0 = System.nanoTime();
            go.countDown();
            boolean good = done.await(40, TimeUnit.SECONDS);
            long[] stuck = ManagementFactory.getThreadMXBean().findDeadlockedThreads();
            System.out.println("round " + r + ": " + (good ? "all answered" : done.getCount() + " never answered") + " after " + (System.nanoTime() - t0) / 1000000 + " ms");
            if (!good || stuck != null) {
                if (stuck != null) for (ThreadInfo i : ManagementFactory.getThreadMXBean().getThreadInfo(stuck, 6)) System.out.print(i);
                System.out.println("SOME FAILED");
                System.exit(1);
            }
        }
        sieve();
        System.out.println("ALL PASSED");
        System.exit(0);
    }

    private static void answer(String route, String q) {
        JsonObject r = BuilderApi.call(route, o(q), data);
        if (r == null || r.has("error") && r.get("error").getAsString().startsWith("Something went wrong")) throw new IllegalStateException(route + " " + q + ": " + r);
    }
}
