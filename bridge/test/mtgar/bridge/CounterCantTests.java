// Proliferate fork. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import static mtgar.bridge.LiveTests.check;
import static mtgar.bridge.LiveTests.game;
import static mtgar.bridge.LiveTests.playerIn;
import static mtgar.bridge.LiveTests.policy;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** A counterspell on a spell that can't be countered: asked first, and the log says why it did nothing. */
final class CounterCantTests {
    private CounterCantTests() {}

    record Seen(List<String> asked, int targetQuestions, String log, long yours, long theirs, int theirHand) {}

    /** backFirst: answer "Go back" once, then pick the same spell again. */
    private static Seen play(String scenario, boolean backFirst) throws Exception {
        List<String> asked = new ArrayList<>();
        int[] targets = new int[1];
        JsonObject[] last = new JsonObject[1];
        ScriptPolicy you = new ScriptPolicy(List.of(JsonParser.parseString("{\"kind\":\"priority\",\"pick\":\"Cast An Offer You Can't Refuse\"}").getAsJsonObject())) {
            @Override
            protected JsonObject decide(JsonObject d) {
                if (d.has("state")) last[0] = d.getAsJsonObject("state");
                String prompt = String.valueOf(str(d, "prompt"));
                if (prompt.contains("can't be countered")) {
                    asked.add(prompt);
                    JsonObject r = new JsonObject();
                    com.google.gson.JsonArray c = new com.google.gson.JsonArray();
                    c.add(backFirst && asked.size() == 1 ? 1 : 0);
                    r.add("choose", c);
                    return r;
                }
                if ("choose".equals(str(d, "kind")) && d.getAsJsonArray("options").toString().contains("stackItem")) targets[0]++;
                boolean done = last[0] != null && "priority".equals(str(d, "kind")) && playerIn(d, "You").getAsJsonArray("hand").toString().indexOf("An Offer") < 0
                        && last[0].getAsJsonArray("stack").isEmpty();
                if (done) { JsonObject r = new JsonObject(); r.addProperty("concede", true); return r; }
                return super.decide(d);
            }
        };
        game(scenario, you, policy("{\"kind\":\"priority\",\"pick\":\"Cast Divination\"}"));
        StringBuilder log = new StringBuilder();
        long yours = 0, theirs = 0;
        int hand = 0;
        synchronized (you.received()) {
            for (JsonObject m : you.received()) {
                if (m.has("log")) for (JsonElement e : m.getAsJsonArray("log")) log.append(e.isJsonPrimitive() ? e.getAsString() : e.toString()).append('\n');
                if (!m.has("state") || !m.get("state").isJsonObject()) continue;
                for (JsonElement e : m.getAsJsonObject("state").getAsJsonArray("players")) {
                    JsonObject p = e.getAsJsonObject();
                    long n = 0;
                    for (JsonElement c : p.getAsJsonArray("battlefield")) if (String.valueOf(ScriptPolicy.str(c.getAsJsonObject(), "name")).startsWith("Treasure")) {
                        n += c.getAsJsonObject().has("count") ? c.getAsJsonObject().get("count").getAsInt() : 1;
                    }
                    if ("You".equals(ScriptPolicy.str(p, "name"))) yours = Math.max(yours, n);
                    else { theirs = Math.max(theirs, n); if (p.has("handCount")) hand = Math.max(hand, p.get("handCount").getAsInt()); }
                }
            }
        }
        System.out.println("  " + scenario + ": asked=" + asked + " target questions=" + targets[0] + " treasures you/opponent=" + yours + "/" + theirs + " opponent hand=" + hand);
        for (String l : log.toString().split("\n")) if (l.contains("counter")) System.out.println("    " + l);
        return new Seen(asked, targets[0], log.toString(), yours, theirs, hand);
    }

    static void cant() throws Exception {
        String ask = "Divination can't be countered (Lier, Disciple of the Drowned). An Offer You Can't Refuse won't stop it. Go ahead?";
        String line = "Divination isn't countered: spells can't be countered (Lier, Disciple of the Drowned)";
        Seen a = play("counter-cant.state", true);
        check(a.asked().equals(List.of(ask, ask)), "asked before the cast, and again after going back: " + a.asked());
        check(a.targetQuestions() == 2, "going back asks for the target again: " + a.targetQuestions());
        check(a.log().contains(line), "the log says why");
        check(a.theirs() == 2 && a.yours() == 0, "the Treasures go to the spell's controller: " + a.theirs() + " / " + a.yours());
        Seen b = play("counter-can.state", false);
        check(b.asked().isEmpty() && !b.log().contains("isn't countered"), "no warning when it works: " + b.asked());
        check(b.theirs() == 2 && b.yours() == 0, "Treasures: " + b.theirs() + " / " + b.yours());
    }
}
