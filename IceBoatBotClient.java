package pl.iceboatbot;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;

public class IceBoatBotClient implements ClientModInitializer {
    public static KeyBinding openGui, toggle, forceStart;

    @Override
    public void onInitializeClient() {
        openGui = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.iceboatbot.gui", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT, "category.iceboatbot"));
        toggle = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.iceboatbot.toggle", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_K, "category.iceboatbot"));
        forceStart = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.iceboatbot.force", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_J, "category.iceboatbot"));

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (openGui.wasPressed()) mc.setScreen(new BotScreen());
            while (toggle.wasPressed()) BotController.toggle();
            while (forceStart.wasPressed()) BotController.forceStart();
            BotController.tick(mc);
        });

        ClientReceiveMessageEvents.GAME.register((message, overlay) -> BotController.onMessage(message.getString()));
        ClientReceiveMessageEvents.CHAT.register((message, signed, sender, params, ts) ->
                BotController.onMessage(message.getString()));
    }
}
