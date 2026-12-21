package pl.iceboatbot;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class BotConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("iceboatbot.json");

    public boolean hasWaypoint = false;
    public double wpX, wpY, wpZ;
    /** Fragment nazwy NPC (puste = najblizszy). */
    public String npcName = "";
    /** Teksty z czatu/actionbara oznaczajace start rundy, oddzielone przecinkiem. Puste = start gdy siedzisz w lodce. */
    public String startTrigger = "";
    public boolean autoRepeat = false;
    public double npcRadius = 4.0;

    /** Cel jazdy (meta) - w ta strone bot jedzie torem z lodu. */
    public boolean hasTarget = false;
    public double tgtX, tgtZ;

    public static BotConfig INSTANCE = load();

    public static BotConfig load() {
        try {
            if (Files.exists(FILE)) {
                BotConfig c = GSON.fromJson(Files.readString(FILE), BotConfig.class);
                if (c != null) return c;
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        return new BotConfig();
    }

    public void save() {
        try {
            Files.writeString(FILE, GSON.toJson(this));
        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}
