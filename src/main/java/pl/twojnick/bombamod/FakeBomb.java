package pl.twojnick.bombamod;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/** Stan efektu - wszystko lokalne, tylko wizualne. */
public final class FakeBomb {
    public static final long LAG_MS = 10_000;   // caly efekt: 10 s zamrozenia
    public static final long TOTAL_MS = 10_000; // po 10 s gracz jest wyrzucany

    private static final class Bomb {
        final String nick;
        final long start;
        boolean init, hang, frozen, announced;
        int stateTicks;
        double fx, fy, fz, baseY;
        float yaw, pitch, head, body;

        Bomb(String nick, long start) { this.nick = nick; this.start = start; }
    }

    private static final Map<String, Bomb> RUNNING = new ConcurrentHashMap<>();
    private static final Set<String> KICKED = ConcurrentHashMap.newKeySet();

    private FakeBomb() {}

    private static String norm(String s) {
        if (s == null) return "";
        String stripped = Formatting.strip(s);
        return (stripped == null ? "" : stripped).toLowerCase(Locale.ROOT);
    }

    private static boolean hit(String k, PlayerEntity p) {
        return k.equals(norm(p.getName().getString()))
            || k.equals(norm(p.getNameForScoreboard()))
            || norm(p.getDisplayName().getString()).contains(k);
    }

    private static PlayerEntity find(MinecraftClient mc, String key) {
        if (mc.world == null) return null;
        for (PlayerEntity p : mc.world.getPlayers()) {
            if (p != mc.player && hit(key, p)) return p;
        }
        return null;
    }

    public static void start(String nick) {
        String k = norm(nick);
        if (RUNNING.containsKey(k) || KICKED.contains(k)) return;
        RUNNING.put(k, new Bomb(nick, System.currentTimeMillis()));
    }

    public static void restore(String nick) {
        String k = norm(nick);
        RUNNING.remove(k);
        KICKED.remove(k);
    }

    /** -1 = nie wystartowano; 0..TOTAL_MS = w trakcie; TOTAL_MS = zakonczone */
    public static long elapsed(String nick) {
        String k = norm(nick);
        if (KICKED.contains(k)) return TOTAL_MS;
        Bomb b = RUNNING.get(k);
        if (b == null) return -1;
        return Math.min(TOTAL_MS, System.currentTimeMillis() - b.start);
    }

    /** Zgodnosc ze starszymi wersjami okna: -1 = nie wystartowano, 0..1 = w trakcie, 2 = koniec */
    public static float progress(String nick) {
        long el = elapsed(nick);
        if (el < 0) return -1f;
        if (el >= TOTAL_MS) return 2f;
        return el / (float) TOTAL_MS;
    }

    public static boolean playerNearby(String nick) {
        return find(MinecraftClient.getInstance(), norm(nick)) != null;
    }

    /** Wolane co klatke z mixina - gracz jest ukryty dopiero po fazie zamrozenia. */
    public static boolean shouldHide(PlayerEntity p) {
        if (RUNNING.isEmpty() && KICKED.isEmpty()) return false;
        for (String k : KICKED) {
            if (hit(k, p)) return true;
        }
        for (Map.Entry<String, Bomb> e : RUNNING.entrySet()) {
            if (hit(e.getKey(), p)) {
                return System.currentTimeMillis() - e.getValue().start >= LAG_MS;
            }
        }
        return false;
    }

    private static void capture(Bomb b, PlayerEntity t, double ox, double oz) {
        b.fx = t.getX() + ox;
        b.fy = b.baseY;
        b.fz = t.getZ() + oz;
        b.yaw = t.getYaw();
        b.pitch = t.getPitch();
        b.head = t.getHeadYaw();
        b.body = t.getBodyYaw();
    }

    private static void pin(Bomb b, PlayerEntity t, double jx, double jy, double jz) {
        t.setPosition(b.fx + jx, b.fy + jy, b.fz + jz);
        t.setVelocity(0, 0, 0);
        t.setYaw(b.yaw);
        t.setPitch(b.pitch);
        t.setHeadYaw(b.head);
        t.setBodyYaw(b.body);
    }

    public static void tick(MinecraftClient mc) {
        if (RUNNING.isEmpty()) return;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        long now = System.currentTimeMillis();

        for (Map.Entry<String, Bomb> e : RUNNING.entrySet()) {
            Bomb b = e.getValue();
            long el = now - b.start;

            if (mc.inGameHud != null && el < TOTAL_MS) {
                mc.inGameHud.setOverlayMessage(
                    Text.literal("Bomba na router • " + (int) Math.ceil((TOTAL_MS - el) / 1000.0) + "s")
                        .formatted(Formatting.RED), false);
            }

            PlayerEntity target = find(mc, e.getKey());

            if (el >= TOTAL_MS) {
                RUNNING.remove(e.getKey());
                KICKED.add(e.getKey());
                continue;
            }

            if (target == null || mc.world == null) continue;

            if (!b.init) {
                b.init = true;
                b.baseY = target.getY();   // stoi / wisi / leci na elytrach - zostaje dokladnie tu
                capture(b, target, 0, 0);
            }

            // stoi w miejscu: nawet bez bloku pod nim lewituje, na elytrach tez wisi
            pin(b, target, 0, 0, 0);
        }
    }
}
