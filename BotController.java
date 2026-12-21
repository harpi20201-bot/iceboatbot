package pl.iceboatbot;

import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.vehicle.AbstractBoatEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public class BotController {
    public enum State { IDLE, WALKING, WAITING, DRIVING, COOLDOWN }

    public static volatile State state = State.IDLE;
    private static volatile boolean startRequested = false;
    private static int walkTicks = 0;
    private static int cooldown = 0;
    private static float prevYaw = Float.NaN;

    // ---------- sterowanie z zewnatrz ----------
    public static void toggle() {
        if (state == State.IDLE) start(); else stop();
    }

    public static void start() {
        BotConfig c = BotConfig.INSTANCE;
        if (c.hasWaypoint) {
            walkTicks = 0;
            state = State.WALKING;
            msg("Ide do waypointa (NPC).");
        } else {
            enterWaiting();
        }
    }

    public static void stop() {
        state = State.IDLE;
        resetDriveState();
        releaseKeys(MinecraftClient.getInstance());
        msg("Zatrzymany.");
    }

    /** Wymusza start jazdy (klawisz J), jesli siedzisz w lodce. */
    public static void forceStart() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player != null && mc.player.getVehicle() instanceof AbstractBoatEntity) {
            resetDriveState();
            state = State.DRIVING;
            msg("Jade!");
        } else {
            msg("Nie siedzisz w lodce.");
        }
    }

    /** Wywolywane dla kazdej wiadomosci z czatu / actionbara. */
    public static void onMessage(String text) {
        if (state != State.WAITING) return;
        String trig = BotConfig.INSTANCE.startTrigger;
        if (trig == null || trig.isBlank()) return;
        String low = text.toLowerCase();
        for (String part : trig.split(",")) {
            String p = part.trim().toLowerCase();
            if (!p.isEmpty() && low.contains(p)) {
                startRequested = true;
                return;
            }
        }
    }

    // ---------- glowna petla ----------
    public static void tick(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.world == null) {
            state = State.IDLE;
            return;
        }
        if (state == State.IDLE) return;
        if (mc.currentScreen != null) {
            // otwarte GUI/czat - nie zostawiaj wcisnietych klawiszy
            if (state == State.DRIVING || state == State.WALKING) releaseKeys(mc);
            if (state == State.DRIVING) resetDriveState();
            return;
        }

        BotConfig cfg = BotConfig.INSTANCE;

        switch (state) {
            case WALKING -> {
                Vec3d t = new Vec3d(cfg.wpX, cfg.wpY, cfg.wpZ);
                double dx = t.x - p.getX(), dz = t.z - p.getZ();
                double dist = Math.hypot(dx, dz);
                if (dist < 2.0 || ++walkTicks > 20 * 120) {
                    releaseKeys(mc);
                    if (dist >= 2.0) msg("Nie doszedlem do waypointa w 2 min, probuje kliknac NPC.");
                    interactWithNpc(mc, p, t);
                    enterWaiting();
                    return;
                }
                float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                p.setYaw(MathHelper.lerpAngleDegrees(0.35f, p.getYaw(), yaw));
                mc.options.forwardKey.setPressed(true);
                mc.options.sprintKey.setPressed(true);
                mc.options.jumpKey.setPressed(p.horizontalCollision);
            }

            case WAITING -> {
                boolean inBoat = p.getVehicle() instanceof AbstractBoatEntity;
                boolean go = cfg.startTrigger == null || cfg.startTrigger.isBlank() ? inBoat : startRequested;
                if (go && inBoat) {
                    startRequested = false;
                    resetDriveState();
                    state = State.DRIVING;
                    msg("Start! Jade.");
                }
            }

            case DRIVING -> {
                if (!(p.getVehicle() instanceof AbstractBoatEntity boat)) {
                    releaseKeys(mc);
                    msg("Wysiadlem z lodki - koniec jazdy.");
                    if (cfg.autoRepeat) {
                        cooldown = 100;
                        state = State.COOLDOWN;
                    } else {
                        state = State.IDLE;
                    }
                    return;
                }
                drive(mc, boat);
            }

            case COOLDOWN -> {
                if (--cooldown <= 0) start();
            }

            default -> { }
        }
    }

    private static void enterWaiting() {
        startRequested = false;
        state = State.WAITING;
        msg("Czekam na start rundy...");
    }

    // ---------- NPC ----------
    private static void interactWithNpc(MinecraftClient mc, ClientPlayerEntity p, Vec3d t) {
        BotConfig cfg = BotConfig.INSTANCE;
        String filter = cfg.npcName == null ? "" : cfg.npcName.toLowerCase();
        Box box = new Box(t, t).expand(cfg.npcRadius);

        Entity best = null;
        double bestScore = Double.MAX_VALUE;
        for (Entity e : mc.world.getOtherEntities(p, box)) {
            if (!(e instanceof LivingEntity)) continue;
            if (!filter.isEmpty() && !e.getName().getString().toLowerCase().contains(filter)) continue;
            double score = e.squaredDistanceTo(t) + (e instanceof ArmorStandEntity ? 100 : 0);
            if (score < bestScore) {
                bestScore = score;
                best = e;
            }
        }
        if (best == null) {
            msg("Nie znalazlem NPC przy waypoincie.");
            return;
        }
        lookAt(p, best.getEyePos());
        mc.interactionManager.interactEntity(p, best, Hand.MAIN_HAND);
        p.swingHand(Hand.MAIN_HAND);
        msg("Kliknalem NPC: " + best.getName().getString());
    }

    private static void lookAt(ClientPlayerEntity p, Vec3d target) {
        Vec3d d = target.subtract(p.getEyePos());
        double h = Math.hypot(d.x, d.z);
        p.setYaw((float) Math.toDegrees(Math.atan2(-d.x, d.z)));
        p.setPitch((float) -Math.toDegrees(Math.atan2(d.y, h)));
    }

    // =====================================================================================
    //  JAZDA: planista toru (Model Predictive Control)
    // =====================================================================================
    //
    // Co tick bot:
    //  1) bierze aktualny stan lodki (pozycja, predkosc, yaw, predkosc obrotu),
    //  2) SYMULUJE fizyke lodki Minecrafta (tarcie lodu, ciag 0.04, A/D = +-1 st./tick predkosci
    //     obrotu, kolizje ze scianami z utrata predkosci) dla wszystkich kombinacji sterowania
    //     {lewo, prosto, prawo} w kilku odcinkach o rosnacej dlugosci (~39 ticków do przodu),
    //  3) ocenia kazda trase: dystans pokonany do przodu (= szybkosc), kary za uderzenia w sciany,
    //     za jazde blisko scian, za zbedne kręcenie i za inne lodki na trasie,
    //  4) wciska pierwszy ruch najlepszej trasy i za tick liczy wszystko od nowa.
    // Dzieki temu bot sam wybiera wyprzedzajace wejscie w zakret, tnie zakrety od wewnatrz,
    // trzyma sie srodka toru i jedzie prosto, gdy nic nie stoi na przeszkodzie.

    private static final int[] SEG = {1, 2, 4, 6, 10, 16};          // dlugosci odcinkow (ticki)
    private static final int TOTAL;
    static {
        int s = 0;
        for (int v : SEG) s += v;
        TOTAL = s;
    }
    private static final int COAST = 8;                              // dobieg po horyzoncie (kontrola "czy za horyzontem jest sciana")
    private static final int[] ORD_N = {0, -1, 1}, ORD_L = {-1, 0, 1}, ORD_R = {1, 0, -1};

    private static final double LEAD = 0.70;   // pol szerokosci hitboxa (krawedz natarcia)
    private static final double SIDE = 0.64;   // probki boczne (nieco mniej, zeby jazda wzdluz sciany nie byla blokowana)
    private static final double FR_ICE = 0.98, FR_BLUE = 0.989;
    private static final double THRUST = 0.04, TURN_THRUST = 0.005;
    private static final double DEG = Math.PI / 180.0;

    // wagi oceny
    private static final double HIT_BASE = 10.0;     // stala kara za kontakt ze sciana
    private static final double HIT_SPEED = 80.0;    // kara za kazdy blok/tick utraconej predkosci
    private static final double STEER_COST = 0.25;   // kara za tick wcisniecia A/D (jazda prosto)
    private static final double NEAR_STRONG = 10.0;  // sciana blisko (pierscien wewnetrzny)
    private static final double NEAR_WIDE = 2.0;     // sciana w poblizu (pierscien zewnetrzny)

    // indeksy stanu symulacji
    private static final int X = 0, Z = 1, VX = 2, VZ = 3, YAW = 4, YV = 5, PEN = 6;
    private static final double[][] ST = new double[SEG.length + 2][7];

    // cache pol toru: 0 = niejezdne/sciana, 1 = lod, 2 = blekitny lod
    private static final Long2ByteOpenHashMap cache = new Long2ByteOpenHashMap();
    static { cache.defaultReturnValue((byte) -1); }
    private static final BlockPos.Mutable MUT = new BlockPos.Mutable();
    private static World pw;
    private static int iceY = Integer.MIN_VALUE, wallY0, wallY1, cacheAge = 0;

    private static double sx0, sz0, capSpeed, wideMargin, dmax;
    private static double bestScore;
    private static int bestFirst, lastCtl = 0;

    // przeciwnicy (inne lodki)
    private static final int MAX_OPP = 8;
    private static final double[] oX = new double[MAX_OPP], oZ = new double[MAX_OPP],
            oVX = new double[MAX_OPP], oVZ = new double[MAX_OPP];
    private static int oN = 0;
    private static Map<Integer, double[]> oppPrev = new HashMap<>();

    private static void resetDriveState() {
        prevYaw = Float.NaN;
        lastCtl = 0;
        cache.clear();
        oppPrev.clear();
        iceY = Integer.MIN_VALUE;
    }

    private static void drive(MinecraftClient mc, AbstractBoatEntity boat) {
        BotConfig cfg = BotConfig.INSTANCE;
        World w = mc.world;

        float yaw = boat.getYaw();
        double yawRate = Float.isNaN(prevYaw) ? 0.0 : MathHelper.wrapDegrees(yaw - prevYaw);
        prevYaw = yaw;
        Vec3d vel = boat.getVelocity();
        double speed = Math.hypot(vel.x, vel.z);

        prepareWorld(w, boat);
        scanOpponents(w, boat);

        sx0 = boat.getX();
        sz0 = boat.getZ();
        capSpeed = cfg.maxSpeed;
        wideMargin = MathHelper.clamp(cfg.clearance, 0.8, 2.5);
        dmax = (speed + THRUST * TOTAL) * TOTAL;

        double[] s0 = ST[0];
        s0[X] = sx0; s0[Z] = sz0; s0[VX] = vel.x; s0[VZ] = vel.z;
        s0[YAW] = yaw; s0[YV] = yawRate; s0[PEN] = 0;

        bestScore = -Double.MAX_VALUE;
        bestFirst = 0;
        search(0, 0, 0);
        int ctl = bestFirst;
        lastCtl = ctl;

        boolean gas = capSpeed <= 0 || speed < capSpeed;
        mc.options.forwardKey.setPressed(gas);
        mc.options.backKey.setPressed(false);
        mc.options.sprintKey.setPressed(false);
        mc.options.leftKey.setPressed(ctl < 0);
        mc.options.rightKey.setPressed(ctl > 0);

        if (cfg.debug && mc.player != null) {
            mc.player.sendMessage(Text.literal(String.format(Locale.ROOT,
                    "v=%.2f score=%.1f yawV=%+.1f opp=%d %s",
                    speed, bestScore, yawRate, oN, ctl < 0 ? "A" : ctl > 0 ? "D" : "-")), true);
        }
    }

    // ---------- przeszukiwanie sekwencji sterowania ----------
    private static void search(int lvl, int t0, int first) {
        if (lvl == SEG.length) {
            evalLeaf(first, t0);
            return;
        }
        double[] cur = ST[lvl], nxt = ST[lvl + 1];
        int[] ord = lastCtl < 0 ? ORD_L : lastCtl > 0 ? ORD_R : ORD_N;
        for (int c : ord) {
            System.arraycopy(cur, 0, nxt, 0, 7);
            step(nxt, c, SEG[lvl], t0);
            // odcinanie galezi, ktore nie moga pobic dotychczasowego najlepszego wyniku
            if (bestScore > -1e17 && dmax - nxt[PEN] + 1.0 < bestScore) continue;
            search(lvl + 1, t0 + SEG[lvl], lvl == 0 ? c : first);
        }
    }

    private static void evalLeaf(int first, int t0) {
        double[] L = ST[SEG.length];
        double disp = Math.hypot(L[X] - sx0, L[Z] - sz0);          // ile bokow do przodu (wiec i jak szybko)
        double score = disp - L[PEN] - 0.5 * Math.abs(L[YV]);       // nie koncz w obrocie
        double spd = Math.hypot(L[VX], L[VZ]);
        if (spd > 0.3) {                                            // lodka ustawiona wzdluz ruchu = pelny ciag
            double va = Math.toDegrees(Math.atan2(-L[VX], L[VZ]));
            score -= 0.04 * Math.abs(MathHelper.wrapDegrees(L[YAW] - va));
        }
        // dobieg bez sterowania za horyzontem - karze trasy konczace sie tuz przed sciana
        double[] C = ST[SEG.length + 1];
        System.arraycopy(L, 0, C, 0, 7);
        step(C, 0, COAST, t0);
        score -= 0.6 * (C[PEN] - L[PEN]);

        if (first == lastCtl) score += 0.3;                         // stabilnosc decyzji
        if (score > bestScore) {
            bestScore = score;
            bestFirst = first;
        }
    }

    // ---------- symulacja fizyki lodki (jeden odcinek ze stalym sterowaniem c) ----------
    private static void step(double[] s, int c, int len, int t0) {
        double x = s[X], z = s[Z], vx = s[VX], vz = s[VZ], yaw = s[YAW], yv = s[YV], pen = s[PEN];
        double fr = cell(x, z) == 2 ? FR_BLUE : FR_ICE;

        for (int k = 0; k < len; k++) {
            // kolejnosc jak w BoatEntity: tarcie -> sterowanie -> ciag -> ruch
            vx *= fr; vz *= fr; yv *= fr;
            yv += c;
            yaw += yv;
            boolean gas = capSpeed <= 0 || Math.hypot(vx, vz) < capSpeed;
            double f = gas ? THRUST : (c != 0 ? TURN_THRUST : 0.0);
            double r = yaw * DEG;
            vx -= Math.sin(r) * f;
            vz += Math.cos(r) * f;

            if (vx != 0.0) {
                if (freeX(x, z, vx)) x += vx;
                else { pen += HIT_BASE + HIT_SPEED * Math.abs(vx); vx = 0.0; }
            }
            if (vz != 0.0) {
                if (freeZ(x, z, vz)) z += vz;
                else { pen += HIT_BASE + HIT_SPEED * Math.abs(vz); vz = 0.0; }
            }
            if (c != 0) pen += STEER_COST;
            if (oN > 0) pen += oppPenalty(x, z, t0 + k + 1);
        }
        pen += proximity(x, z) * (0.5 + 0.1 * len);

        s[X] = x; s[Z] = z; s[VX] = vx; s[VZ] = vz; s[YAW] = yaw; s[YV] = yv; s[PEN] = pen;
    }

    private static boolean freeX(double x, double z, double dx) {
        double edge = dx > 0 ? LEAD : -LEAD;
        int n = (int) Math.ceil(Math.abs(dx) / 0.9);
        for (int i = 1; i <= n; i++) {
            double px = x + dx * i / n + edge;
            if (cell(px, z) == 0 || cell(px, z + SIDE) == 0 || cell(px, z - SIDE) == 0) return false;
        }
        return true;
    }

    private static boolean freeZ(double x, double z, double dz) {
        double edge = dz > 0 ? LEAD : -LEAD;
        int n = (int) Math.ceil(Math.abs(dz) / 0.9);
        for (int i = 1; i <= n; i++) {
            double pz = z + dz * i / n + edge;
            if (cell(x, pz) == 0 || cell(x + SIDE, pz) == 0 || cell(x - SIDE, pz) == 0) return false;
        }
        return true;
    }

    /** Kara za bliskosc scian: pierscien wewnetrzny (mocny) i zewnetrzny (lagodny). */
    private static double proximity(double x, double z) {
        double a = LEAD + 0.45, d = a * 0.75, b = LEAD + wideMargin;
        double s = 0;
        if (cell(x + a, z) == 0) s += NEAR_STRONG;
        if (cell(x - a, z) == 0) s += NEAR_STRONG;
        if (cell(x, z + a) == 0) s += NEAR_STRONG;
        if (cell(x, z - a) == 0) s += NEAR_STRONG;
        if (cell(x + d, z + d) == 0) s += NEAR_STRONG * 0.6;
        if (cell(x + d, z - d) == 0) s += NEAR_STRONG * 0.6;
        if (cell(x - d, z + d) == 0) s += NEAR_STRONG * 0.6;
        if (cell(x - d, z - d) == 0) s += NEAR_STRONG * 0.6;
        if (cell(x + b, z) == 0) s += NEAR_WIDE;
        if (cell(x - b, z) == 0) s += NEAR_WIDE;
        if (cell(x, z + b) == 0) s += NEAR_WIDE;
        if (cell(x, z - b) == 0) s += NEAR_WIDE;
        return s;
    }

    private static double oppPenalty(double x, double z, int t) {
        double tt = Math.min(t, 20), pen = 0;
        for (int i = 0; i < oN; i++) {
            double ax = Math.abs(x - (oX[i] + oVX[i] * tt));
            double az = Math.abs(z - (oZ[i] + oVZ[i] * tt));
            if (ax < 1.5 && az < 1.5) pen += 10.0;
            else if (ax < 2.6 && az < 2.6) pen += 1.2;
        }
        return pen;
    }

    // ---------- mapa toru ----------
    private static void prepareWorld(World w, AbstractBoatEntity boat) {
        double y = boat.getY();
        int iy = MathHelper.floor(y - 0.5);
        int w0 = MathHelper.floor(y + 0.25);
        int w1 = MathHelper.floor(y + 0.6);
        if (w != pw || iy != iceY || w0 != wallY0 || w1 != wallY1 || ++cacheAge >= 10 || cache.size() > 200_000) {
            cache.clear();
            cacheAge = 0;
            pw = w;
            iceY = iy;
            wallY0 = w0;
            wallY1 = w1;
        }
    }

    private static int cell(double x, double z) {
        int bx = MathHelper.floor(x), bz = MathHelper.floor(z);
        long key = ((long) bx << 32) | (bz & 0xFFFFFFFFL);
        byte v = cache.get(key);
        if (v != -1) return v;
        v = (byte) computeCell(bx, bz);
        cache.put(key, v);
        return v;
    }

    /** 0 = sciana / brak lodu, 1 = lod, 2 = blekitny lod. */
    private static int computeCell(int bx, int bz) {
        int ice = iceType(bx, iceY, bz);
        if (ice == 0) ice = iceType(bx, iceY - 1, bz);
        if (ice == 0) return 0;
        for (int wy = wallY0; wy <= wallY1; wy++) {
            MUT.set(bx, wy, bz);
            BlockState st = pw.getBlockState(MUT);
            if (!st.getCollisionShape(pw, MUT).isEmpty()) return 0;
        }
        return ice;
    }

    private static int iceType(int bx, int by, int bz) {
        MUT.set(bx, by, bz);
        Block b = pw.getBlockState(MUT).getBlock();
        if (b == Blocks.BLUE_ICE) return 2;
        if (b == Blocks.ICE || b == Blocks.PACKED_ICE || b == Blocks.FROSTED_ICE) return 1;
        return 0;
    }

    private static void scanOpponents(World w, AbstractBoatEntity boat) {
        oN = 0;
        Map<Integer, double[]> now = new HashMap<>();
        Box box = boat.getBoundingBox().expand(45.0, 4.0, 45.0);
        for (Entity e : w.getOtherEntities(boat, box)) {
            if (!(e instanceof AbstractBoatEntity) || e == boat) continue;
            double[] pr = oppPrev.get(e.getId());
            double vx = 0, vz = 0;
            if (pr != null) {
                vx = 0.6 * (e.getX() - pr[0]) + 0.4 * pr[2];
                vz = 0.6 * (e.getZ() - pr[1]) + 0.4 * pr[3];
            }
            now.put(e.getId(), new double[]{e.getX(), e.getZ(), vx, vz});
            if (oN < MAX_OPP) {
                oX[oN] = e.getX();
                oZ[oN] = e.getZ();
                oVX[oN] = vx;
                oVZ[oN] = vz;
                oN++;
            }
        }
        oppPrev = now;
    }

    // ---------- pomocnicze ----------
    private static void releaseKeys(MinecraftClient mc) {
        mc.options.forwardKey.setPressed(false);
        mc.options.backKey.setPressed(false);
        mc.options.leftKey.setPressed(false);
        mc.options.rightKey.setPressed(false);
        mc.options.sprintKey.setPressed(false);
        mc.options.jumpKey.setPressed(false);
    }

    private static void msg(String s) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player != null) mc.player.sendMessage(Text.literal("§b[IceBoatBot] §f" + s), false);
    }
}
