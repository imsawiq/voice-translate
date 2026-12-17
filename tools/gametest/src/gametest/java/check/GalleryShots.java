package check;

import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.CameraType;
import de.maxhenkel.voicechat.gui.widgets.ImageButton;
import net.minecraft.world.entity.player.ChatVisiblity;
import net.minecraft.client.gui.components.events.GuiEventListener;
import org.sawiq.voicetranslate.caption.Caption;
import org.sawiq.voicetranslate.caption.CaptionBoard;
import org.sawiq.voicetranslate.client.VoiceTranslateClient;
import org.sawiq.voicetranslate.client.ui.GuideScreen;
import org.sawiq.voicetranslate.client.ui.SettingsScreen;

/**
 * The mod page's gallery, in English at 1920x1080 like the voice changer's:
 * subtitles in the world, the guide, the main settings pages and the button
 * in Simple Voice Chat's menu. Runs only with VT_GALLERY=1, so the regular
 * check stays quick; screenshots land in screenshots/ as gallery-*.png.
 */
public class GalleryShots implements FabricClientGameTest {
    private static final int WIDTH = 1920;
    private static final int HEIGHT = 1080;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (System.getenv("VT_GALLERY") == null) {
            return;
        }
        context.runOnClient(client -> {
            client.options.languageCode = "en_us";
            client.getLanguageManager().setSelected("en_us");
            client.reloadResourcePacks();
            // "Saving world" in a corner would land in whichever shot is taken during an autosave.
            client.options.showAutosaveIndicator().set(false);
            // Without this Simple Voice Chat posts "Press V to set up" and shows the mic crossed out.
            de.maxhenkel.voicechat.VoicechatClient.CLIENT_CONFIG.onboardingFinished.set(true).save();
            de.maxhenkel.voicechat.VoicechatClient.CLIENT_CONFIG.muted.set(false).save();
        });
        context.getInput().resizeWindow(WIDTH, HEIGHT);
        context.waitTicks(100);
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            context.waitTicks(40);

            context.runOnClient(client -> {
                client.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                // The welcome lines in chat would sit right under the subtitle panel.
                client.options.chatVisibility().set(ChatVisiblity.HIDDEN);
                var dubbing = VoiceTranslateClient.INSTANCE.config().dubbing;
                dubbing.dubOthers = true;
                dubbing.translateMySpeech = true;
                publishSamples(VoiceTranslateClient.INSTANCE.captions(), client.player.getUUID());
            });
            context.waitTicks(10);
            shot(context, "1-subtitles");
            context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));

            context.setScreen(() -> new GuideScreen(null));
            context.waitTicks(4);
            shot(context, "2-guide");
            context.clickScreenButton("voice-translate.guide.next");
            context.waitTicks(4);
            shot(context, "3-guide-engine");

            for (SettingsScreen.Page page : new SettingsScreen.Page[] {
                    SettingsScreen.Page.GENERAL, SettingsScreen.Page.SPEECH, SettingsScreen.Page.TRANSLATION,
                    SettingsScreen.Page.DISPLAY, SettingsScreen.Page.VOICE}) {
                context.setScreen(() -> new SettingsScreen(null, page));
                context.waitTicks(4);
                shot(context, "4-" + page.name().toLowerCase());
            }

            context.setScreen(() -> new de.maxhenkel.voicechat.gui.VoiceChatScreen());
            context.waitTicks(4);
            double[] button = context.computeOnClient(client -> {
                ImageButton last = null;
                for (GuiEventListener child : client.gui.screen().children()) {
                    if (child instanceof ImageButton icon) {
                        last = icon;
                    }
                }
                double scale = client.getWindow().getGuiScale();
                return last == null ? null : new double[] {
                        (last.getX() + last.getWidth() / 2.0) * scale, (last.getY() + last.getHeight() / 2.0) * scale};
            });
            System.out.println("[gallery] Voice Translate button at " + (button == null ? "none" : button[0] + "," + button[1]));
            if (button != null) {
                context.getInput().setCursorPos(button[0], button[1]);
                context.waitTicks(2);
                context.getInput().moveCursor(1, 0);
                context.waitTicks(20);
            }
            shot(context, "5-svc-menu");
            context.setScreen(() -> null);
        }
    }

    private static void shot(ClientGameTestContext context, String name) {
        context.takeScreenshot(TestScreenshotOptions.of("gallery-" + name).disableCounterPrefix());
    }

    /** The player's own sentence shows as a bubble over their head; another player's goes to the panel. */
    private static void publishSamples(CaptionBoard board, UUID self) {
        long now = System.currentTimeMillis();
        board.publish(new Caption(1, self, "Steve", "Эй, иди за мной в Незер, у меня есть эндер-жемчуг.",
                "Hey, follow me to the Nether, I have ender pearls.", "ru", true, true, now - 2500, now - 2000));
        board.publish(new Caption(2, UUID.randomUUID(), "Alex", "Wo seid ihr? Ich bin am Spawn.",
                "Where are you? I'm at spawn.", "de", true, true, now - 1500, now - 1000));
    }
}
