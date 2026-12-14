package video;

import arc.ApplicationListener;
import arc.Core;
import arc.Events;
import arc.files.Fi;
import arc.func.Boolc;
import arc.func.Cons;
import arc.func.Intc;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import arc.math.Mathf;
import arc.scene.style.Drawable;
import arc.scene.ui.Button;
import arc.scene.ui.layout.Scl;
import arc.scene.utils.Elem;
import arc.util.*;
import arc.video.FfMpeg;
import arc.video.VideoPlayer;
import arc.video.VideoPlayerCreator;
import mindustry.Vars;
import mindustry.audio.SoundControl;
import mindustry.core.GameState;
import mindustry.game.EventType;
import mindustry.graphics.MenuRenderer;
import mindustry.mod.Mod;
import mindustry.ui.dialogs.SettingsMenuDialog;

import java.io.*;

public class MenuVideoMod extends Mod{
    boolean loaded = false, shouldUpdateRenderer = false;
    Fi videoPath = Vars.dataDirectory.child("video"), curFi;
    VideoPlayer player;
    Boolc f1 = b -> shouldUpdateRenderer = true;
    Runnable f2 = () -> {
        String str = Core.settings.getString("video-path");
        if(str.isEmpty()) return;
        Fi file = videoPath.child(str);
        try {
            loaded = player.load(file);
            curFi = file;
        } catch (FileNotFoundException ex) {
            StringWriter sw = new StringWriter();
            ex.printStackTrace(new PrintWriter(sw));
            Log.warn("[MenuVideo] fail to loading video file: " + sw);
        }
    };
    Intc f3 = vol -> player.setVolume(vol / 100f);

    @Override
    public void init() {
        if ((OS.isWindows && !OS.isARM) || OS.isLinux || OS.isMac) {
            try {
                FfMpeg.setLibraryFilePath(Vars.mods.getMod(this.getClass()).file.path());
                FfMpeg.loadLibraries();
            } catch (Exception e) {
                Log.info("e.toString(): " + e);
                Log.info("e.getMessage(): " + e.getMessage());
            }
            if(!FfMpeg.isLoaded()) throw new RuntimeException("[MenuVideo] fail to loading native library.");
        }
    }

    @SuppressWarnings("deprecation")
    public MenuVideoMod() {
        Events.on(EventType.ClientLoadEvent.class, e -> {
            if (!videoPath.exists()) videoPath.mkdirs();
            player = VideoPlayerCreator.createVideoPlayer();
            Vars.control.sound = new VideoSoundControl();
            player.setLooping(true);
            Vars.ui.settings.addCategory("@settings.video-settings", tab -> {
                tab.checkPref("video-enabled", false, f1);
                tab.textPref("video-path", "");
                tab.sliderPref("video-volume", 100, 0, 100, m -> m + "%", f3);

                tab.getSettings().add(new SettingsMenuDialog.SettingsTable.Setting("video-reload") {
                    @Override
                    public void add(SettingsMenuDialog.SettingsTable table) {
                        this.addDesc(table.add(Elem.newButton(title, f2)).minWidth(Math.min(330f, Core.graphics.getWidth() / 1.2f / Scl.scl(1f))).fillX().height(45f).left().padTop(7f).get());
                        table.row();
                    }
                });
                tab.rebuild();
            });
            f2.run();
            f1.get(Core.settings.getBool("video-enabled"));
            f3.get(Core.settings.getInt("video-volume"));
        });
        Events.on(EventType.DisposeEvent.class, e -> player.dispose());
        Events.on(EventType.StateChangeEvent.class, e -> {
            if(player == null) return;
            if(e.to == GameState.State.menu){
                try {
                    player.setLooping(true);
                    player.play(curFi);
                } catch (FileNotFoundException ex) {
                    StringWriter sw = new StringWriter();
                    ex.printStackTrace(new PrintWriter(sw));
                    Log.warn("[MenuVideo] fail to loading video file: " + sw);
                }
            }else if(player.isPlaying()){
                player.stop();
            }
        });
        Core.app.addListener(new ApplicationListener(){
            @Override
            public void update() {
                if(shouldUpdateRenderer && Vars.state.isMenu()) {
                    MenuRenderer renderer = Core.settings.getBool("video-enabled") && videoPath.exists() && loaded ? new VideoMenuRenderer() : new MenuRenderer();
                    if(Reflect.get(Vars.ui.menufrag, "renderer").getClass() != renderer.getClass()){
                        Reflect.<MenuRenderer>get(Vars.ui.menufrag, "renderer").dispose();
                        Reflect.set(Vars.ui.menufrag, "renderer", renderer);
                    }
                    shouldUpdateRenderer = false;
                }
            }
            public void pause(){
                if(player != null) player.pause();
            }
            public void resume(){
                if(player != null && Vars.state.isMenu() && Core.settings.getBool("video-enabled")) player.resume();
            }
        });
    }

    private class VideoMenuRenderer extends MenuRenderer {
        public VideoMenuRenderer() {
        }
        @Override
        public void render() {
            if(player.isDisposed() || !loaded) return;
            player.update();
            if(player.getTexture() == null) return;
            TextureRegion tex = new TextureRegion(player.getTexture());
            Draw.rect(tex, Core.graphics.getWidth() / 2f, Core.graphics.getHeight() / 2f, Core.graphics.getWidth(), Core.graphics.getHeight());
            Draw.flush();
        }

        @Override
        public void dispose() {
            player.stop();
        }
    }

    private static class VideoSoundControl extends SoundControl {
        @Override
        public void update() {
            if (!Core.settings.getBool("video-enabled") && !Vars.state.isMenu()) {
                fade = 1f;
                super.update();
            }
            else {
                fade = Mathf.clamp(fade - Time.delta / foutTime);
                if (current != null) {
                    current.setVolume(fade * volumeMultiplier());
                }
                if(fade <= 0.01f)stop();
            }
        }
    }
}
