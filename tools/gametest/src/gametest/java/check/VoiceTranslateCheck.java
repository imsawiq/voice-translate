package check;

import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import org.sawiq.voicetranslate.caption.Caption;
import org.sawiq.voicetranslate.caption.CaptionBoard;
import org.sawiq.voicetranslate.client.VoiceTranslateClient;
import org.sawiq.voicetranslate.client.ui.GuideScreen;
import org.sawiq.voicetranslate.client.ui.SettingsScreen;

/**
 * Screenshots of the guide, every settings page, the subtitle panel in the
 * world, and Simple Voice Chat's menu. The language is ru_ru unless the
 * VT_LANG environment variable names another, such as en_us for the mod page.
 */
public class VoiceTranslateCheck implements FabricClientGameTest {
    /** GLFW_KEY_PAGE_DOWN; GLFW itself is not on the test classpath. */
    private static final int PAGE_DOWN = 267;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (System.getenv("VT_GALLERY") != null) {
            return;
        }
        String language = System.getenv().getOrDefault("VT_LANG", "ru_ru");
        boolean isRussian = language.startsWith("ru");
        context.runOnClient(client -> {
            client.options.languageCode = language;
            client.getLanguageManager().setSelected(language);
            client.reloadResourcePacks();
        });
        context.waitTicks(100);
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            context.waitTicks(40);
            context.runOnClient(client -> publishSamples(VoiceTranslateClient.INSTANCE.captions(), isRussian));
            context.waitTicks(10);
            context.takeScreenshot("vt-hud");

            context.setScreen(() -> new GuideScreen(null));
            for (int step = 1; step <= 5; step++) {
                context.waitTicks(4);
                context.takeScreenshot("vt-guide-" + step);
                if (step < 5) {
                    context.clickScreenButton("voice-translate.guide.next");
                }
            }
            for (SettingsScreen.Page page : SettingsScreen.Page.values()) {
                context.setScreen(() -> new SettingsScreen(null, page));
                context.waitTicks(4);
                context.takeScreenshot("vt-" + page.name().toLowerCase());
                // The lower half of the longer pages, where wrapped explanations sit.
                context.getInput().pressKey(PAGE_DOWN);
                context.waitTicks(2);
                context.takeScreenshot("vt-" + page.name().toLowerCase() + "-lower");
            }
            context.setScreen(() -> new de.maxhenkel.voicechat.gui.VoiceChatScreen());
            context.waitTicks(4);
            context.takeScreenshot("svc-menu");
            context.setScreen(() -> null);
        }
    }

    /** Two players speaking other languages, translated into the game's one. */
    private static void publishSamples(CaptionBoard board, boolean isRussian) {
        long now = System.currentTimeMillis();
        if (isRussian) {
            board.publish(new Caption(1, UUID.randomUUID(), "Steve", "Hey, follow me to the nether. I have ender pearls and a diamond pickaxe.",
                    "Эй, следуй за мной в Незер. У меня есть эндер-жемчуг и алмазная кирка.", "en", true, true, now - 3000, now - 2000));
            board.publish(new Caption(2, UUID.randomUUID(), "Alex", "Wo seid ihr? Ich bin am Spawn.",
                    "Где вы? Я на спавне.", "de", true, true, now - 1500, now - 1000));
        } else {
            board.publish(new Caption(1, UUID.randomUUID(), "Steve", "Эй, иди за мной в Незер, у меня есть эндер-жемчуг и алмазная кирка.",
                    "Hey, follow me to the Nether, I have ender pearls and a diamond pickaxe.", "ru", true, true, now - 3000, now - 2000));
            board.publish(new Caption(2, UUID.randomUUID(), "Alex", "Wo seid ihr? Ich bin am Spawn.",
                    "Where are you? I'm at spawn.", "de", true, true, now - 1500, now - 1000));
        }
    }
}
