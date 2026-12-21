package pl.iceboatbot;

import net.minecraft.block.Block;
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

public class BotController {
    public enum State { IDLE, WALKING, WAITING, DRIVING, COOLDOWN }

    public static volatile State state = State.IDLE;
    private static volatile boolean startRequested = false;
    private static int walkTicks = 0;
    private static int cooldown = 0;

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
        releaseKeys(MinecraftClient.getInstance());
        msg("Zatrzymany.");
    }

    /** Wymusza start jazdy (klawisz J), jesli siedzisz w lodce. */
    public static void forceStart() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player != null && mc.player.getVehicle() instanceof AbstractBoatEntity) {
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
        if (state == State.IDLE || mc.currentScreen != null) return;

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

    // ---------- jazda po lodzie ----------
    private static void drive(MinecraftClient mc, AbstractBoatEntity boat) {
        float boatYaw = boat.getYaw();
        int bestAngle = 0;
        double bestScore = -1e9;

        for (int a = -50; a <= 50; a += 10) {
            double rad = Math.toRadians(boatYaw + a);
            double fx = -Math.sin(rad), fz = Math.cos(rad);
            int run = 0;
            double side = 0;
            for (int d = 2; d <= 14; d++) {
                double x = boat.getX() + fx * d;
                double z = boat.getZ() + fz * d;
                if (!iceAt(mc.world, x, boat.getY(), z)) break;
                run++;
                if (d <= 8) { // bonus za jazde srodkiem toru
                    if (iceAt(mc.world, x - fz * 1.5, boat.getY(), z + fx * 1.5)) side += 0.5;
                    if (iceAt(mc.world, x + fz * 1.5, boat.getY(), z - fx * 1.5)) side += 0.5;
                }
            }
            double score = run * 3 + side - Math.abs(a) * 0.1;
            if (score > bestScore) {
                bestScore = score;
                bestAngle = a;
            }
        }

        mc.options.forwardKey.setPressed(true);
        mc.options.rightKey.setPressed(bestAngle > 5);
        mc.options.leftKey.setPressed(bestAngle < -5);
    }

    private static boolean iceAt(World w, double x, double y, double z) {
        for (double dy : new double[]{-0.5, -1.5}) {
            Block b = w.getBlockState(BlockPos.ofFloored(x, y + dy, z)).getBlock();
            if (b == Blocks.ICE || b == Blocks.PACKED_ICE || b == Blocks.BLUE_ICE || b == Blocks.FROSTED_ICE) {
                return true;
            }
        }
        return false;
    }

    // ---------- pomocnicze ----------
    private static void releaseKeys(MinecraftClient mc) {
        mc.options.forwardKey.setPressed(false);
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
