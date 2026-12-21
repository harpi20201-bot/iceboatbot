package pl.iceboatbot;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.Locale;

public class BotScreen extends Screen {
    private TextFieldWidget xField, yField, zField, npcField, triggerField, tgtXField, tgtZField;
    private ButtonWidget repeatBtn;

    public BotScreen() {
        super(Text.literal("Ice Boat Bot"));
    }

    @Override
    protected void init() {
        BotConfig c = BotConfig.INSTANCE;
        int left = width / 2 - 100;
        int y = Math.max(20, height / 2 - 115);

        xField = field(left, y + 15, 60, c.hasWaypoint ? fmt(c.wpX) : "");
        yField = field(left + 65, y + 15, 60, c.hasWaypoint ? fmt(c.wpY) : "");
        zField = field(left + 130, y + 15, 60, c.hasWaypoint ? fmt(c.wpZ) : "");

        addDrawableChild(ButtonWidget.builder(Text.literal("Ustaw waypoint na mojej pozycji"), b -> {
            if (client != null && client.player != null) {
                xField.setText(fmt(client.player.getX()));
                yField.setText(fmt(client.player.getY()));
                zField.setText(fmt(client.player.getZ()));
            }
        }).dimensions(left, y + 38, 200, 20).build());

        npcField = field(left, y + 78, 200, c.npcName == null ? "" : c.npcName);
        triggerField = field(left, y + 116, 200, c.startTrigger == null ? "" : c.startTrigger);

        tgtXField = field(left, y + 154, 60, c.hasTarget ? fmt(c.tgtX) : "");
        tgtZField = field(left + 65, y + 154, 60, c.hasTarget ? fmt(c.tgtZ) : "");
        addDrawableChild(ButtonWidget.builder(Text.literal("Cel = tu"), b -> {
            if (client != null && client.player != null) {
                tgtXField.setText(fmt(client.player.getX()));
                tgtZField.setText(fmt(client.player.getZ()));
            }
        }).dimensions(left + 130, y + 154, 70, 20).build());

        repeatBtn = addDrawableChild(ButtonWidget.builder(repeatText(), b -> {
            BotConfig.INSTANCE.autoRepeat = !BotConfig.INSTANCE.autoRepeat;
            b.setMessage(repeatText());
        }).dimensions(left, y + 180, 200, 20).build());

        Text runLabel = Text.literal(BotController.state == BotController.State.IDLE ? "Start" : "Stop");
        addDrawableChild(ButtonWidget.builder(runLabel, b -> {
            apply();
            BotController.toggle();
            close();
        }).dimensions(left, y + 206, 98, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("Zapisz i zamknij"), b -> close())
                .dimensions(left + 102, y + 206, 98, 20).build());
    }

    private TextFieldWidget field(int x, int y, int w, String text) {
        TextFieldWidget f = new TextFieldWidget(textRenderer, x, y, w, 20, Text.empty());
        f.setMaxLength(128);
        f.setText(text);
        addDrawableChild(f);
        return f;
    }

    private Text repeatText() {
        return Text.literal("Powtarzaj rundy automatycznie: " + (BotConfig.INSTANCE.autoRepeat ? "TAK" : "NIE"));
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%.1f", v);
    }

    private static double num(String s) {
        return Double.parseDouble(s.trim().replace(',', '.'));
    }

    private void apply() {
        BotConfig c = BotConfig.INSTANCE;
        try {
            c.wpX = num(xField.getText());
            c.wpY = num(yField.getText());
            c.wpZ = num(zField.getText());
            c.hasWaypoint = true;
        } catch (NumberFormatException e) {
            c.hasWaypoint = false;
        }
        try {
            c.tgtX = num(tgtXField.getText());
            c.tgtZ = num(tgtZField.getText());
            c.hasTarget = true;
        } catch (NumberFormatException e) {
            c.hasTarget = false;
        }
        c.npcName = npcField.getText().trim();
        c.startTrigger = triggerField.getText().trim();
        c.save();
    }

    @Override
    public void close() {
        apply();
        super.close();
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        int left = width / 2 - 100;
        int y = Math.max(20, height / 2 - 115);
        ctx.drawCenteredTextWithShadow(textRenderer, title, width / 2, y - 14, 0xFFFFFF);
        ctx.drawTextWithShadow(textRenderer, "Waypoint NPC (X  Y  Z) - puste = bez chodzenia", left, y + 3, 0xA0A0A0);
        ctx.drawTextWithShadow(textRenderer, "Nazwa NPC (opcjonalnie):", left, y + 66, 0xA0A0A0);
        ctx.drawTextWithShadow(textRenderer, "Start rundy - tekst z czatu (po przecinku):", left, y + 104, 0xA0A0A0);
        ctx.drawTextWithShadow(textRenderer, "Cel jazdy / meta (X  Z) - w ta strone jedzie:", left, y + 142, 0xA0A0A0);
    }
}
