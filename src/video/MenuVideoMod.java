package video;

import arc.ApplicationListener;
import arc.Core;
import arc.Events;
import arc.files.Fi;
import arc.func.Boolc;
import arc.func.Intc;
import arc.func.Prov;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import arc.input.KeyCode;
import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.scene.Element;
import arc.scene.event.InputEvent;
import arc.scene.event.InputListener;
import arc.scene.event.Touchable;
import arc.scene.ui.Button;
import arc.scene.ui.layout.Scl;
import arc.scene.ui.layout.Table;
import arc.scene.utils.Elem;
import arc.util.*;
import arc.video.FfMpeg;
import arc.video.VideoPlayer;
import arc.video.VideoPlayerCreator;
import mindustry.Vars;
import mindustry.audio.SoundControl;
import mindustry.core.GameState;
import mindustry.game.EventType;
import mindustry.gen.Icon;
import mindustry.graphics.MenuRenderer;
import mindustry.mod.Mod;
import mindustry.ui.Styles;
import mindustry.ui.dialogs.SettingsMenuDialog;

import java.io.*;
import java.util.Locale;
import java.util.concurrent.ExecutorService;

public class MenuVideoMod extends Mod{
    boolean loaded = false;
    static boolean shouldStop = false;
    Fi videoPath = Vars.dataDirectory.child("video"), curFi;
    static VideoPlayer player;
    Runnable f2 = () -> {
        if(!Core.settings.getBool("video-enabled")) return;
        String str = Core.settings.getString("video-path");
        if(str == null || str.isEmpty()) return;
        Fi file = videoPath.child(str);
        try {
            loaded = player.load(file);
            curFi = file;
        } catch (FileNotFoundException ex) {
            StringWriter sw = new StringWriter();
            ex.printStackTrace(new PrintWriter(sw));
            Log.warn("[MenuVideo] fail to loading video file: " + sw);
        }
        playCur();
    };
    Boolc f1 = b -> {
        if(b) f2.run(); else player.stop();
        MenuRenderer renderer = b && videoPath.exists() && loaded ? new VideoMenuRenderer() : new MenuRenderer();
        if(Reflect.get(Vars.ui.menufrag, "renderer").getClass() != renderer.getClass()){
            Reflect.<MenuRenderer>get(Vars.ui.menufrag, "renderer").dispose();
            Reflect.set(Vars.ui.menufrag, "renderer", renderer);
        }
    };
    Intc f3 = vol -> player.setVolume(vol / 100f);

    @Override
    public void init() {
        if ((OS.isWindows && !OS.isARM) || OS.isLinux || OS.isMac) {
            try {
                FfMpeg.setLibraryFilePath(Vars.mods.getMod(this.getClass()).file.path());
                FfMpeg.loadLibraries();
            } catch (Exception ignored) {}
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
            Vars.ui.settings.addCategory("@settings.video-settings", "menu-video-tools", tab -> {
                tab.checkPref("video-enabled", false, f1);
                tab.pref(new ChoiceSetting("video-path", () -> videoPath.findAll(
                        f -> f.extension().toLowerCase(Locale.ROOT).matches("^(?:mp4|webm)$")
                ).map(Fi::name).toArray(String.class)));
                tab.sliderPref("video-volume", 100, 0, 100, m -> m + "%", f3);
                tab.pref(new ButtonSetting("video-reload", f2));
            });
            f1.get(Core.settings.getBool("video-enabled"));
            f3.get(Core.settings.getInt("video-volume"));
        });
        Events.on(EventType.DisposeEvent.class, e -> player.dispose());
        Events.on(EventType.StateChangeEvent.class, e -> {
            if(player == null) return;
            if(e.to == GameState.State.menu) playCur();
            else if(player.isPlaying()) player.stop();
        });
        Core.app.addListener(new ApplicationListener(){
            @Override
            public void update() {
                if(Vars.ui.planet != null && Vars.ui.planet.isShown()) player.pause();
                else if (player != null && !player.isPlaying()) player.resume();
            }
            @Override
            public void pause(){
                if(!shouldStop) shouldStop = true;
            }
            @Override
            public void resume(){
                if(shouldStop) shouldStop = false;
            }
        });
    }

    @SuppressWarnings("deprecation")
    void playCur(){
        if(!loaded) f2.run();
        if(!loaded || curFi == null) return;
        try{
            player.setLooping(true);
            player.play(curFi);
        }catch(FileNotFoundException ex){
            StringWriter sw = new StringWriter();
            ex.printStackTrace(new PrintWriter(sw));
            Log.warn("[MenuVideo] fail to play video: " + sw);
        }
    }

    private class VideoMenuRenderer extends MenuRenderer {
        public VideoMenuRenderer() {}
        @Override
        public void render() {
            if(player.isDisposed() || !loaded || Vars.ui.planet.isShown()) return;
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
        public void update(){
            boolean covering = Vars.state.isMenu() && !Vars.ui.planet.isShown() && (shouldStop || player.isPlaying()) && Core.settings.getBool("video-enabled") && player != null && !player.isDisposed();
            if(!covering){
                super.update();
                return;
            }
            fade = Mathf.clamp(fade - Time.delta / foutTime);
            if(current != null) current.setVolume(fade * volumeMultiplier());
        }
    }

    private static class ChoiceSetting extends SettingsMenuDialog.SettingsTable.Setting {
        String[] values;
        String def;
        Prov<String[]> prov;

        private static Table activePopup, activeOverlay;
        private static Element activeAnchor;
        private static boolean pendingClose = false;

        public ChoiceSetting(String name, String def, String[] values){
            super(name);
            this.def = def;
            this.values = values;
            prov = null;
        }

        public ChoiceSetting(String name, Prov<String[]> prov){
            super(name);
            this.def = null;
            this.values = prov.get();
            this.prov = prov;
        }

        @Override
        public void add(SettingsMenuDialog.SettingsTable table){
            if(Core.settings.getString(name, null) == null){
                String defaultVal = def;
                if(defaultVal == null){
                    String[] opts = prov != null ? prov.get() : values;
                    defaultVal = (opts != null && opts.length > 0) ? opts[0] : "";
                }
                Core.settings.put(name, defaultVal);
            }

            Table res = new Table(Styles.grayPanel);
            res.add(title, Styles.outlineLabel).left().pad(8f);
            res.button(b -> {
                b.background(Styles.grayPanel);
                b.label(() -> {
                    String val = Core.settings.getString(name, "");
                    return (val == null || val.isEmpty()) ? Core.bundle.get("noselect") : val;
                }).expandX().left().padLeft(6f);
                b.imageDraw(() -> b.isChecked() ? Icon.downOpen : Icon.leftOpen).right().padRight(6f);
                b.clicked(() -> showDropdown(b));
                b.margin(0f);
            }, Styles.squareTogglet, () -> {}).size(400f, 45f).left();

            this.addDesc(table.add(res).left().padTop(4f).get());
            table.row();
        }

        /**
         * 延迟到下一帧执行，避免在事件回调中同步修改 Scene 结构。
         */
        private static void closeDropdownDeferred(){
            if(pendingClose) return;
            pendingClose = true;
            Core.app.post(() -> {
                pendingClose = false;
                closeDropdownNow();
            });
        }

        private static void closeDropdownNow(){
            if(activePopup != null){
                // 只有仍然挂在 Scene 上才需要移除
                if(activePopup.getScene() != null){
                    activePopup.remove();
                }
                activePopup = null;
            }
            if(activeOverlay != null){
                if(activeOverlay.getScene() != null){
                    activeOverlay.remove();
                }
                activeOverlay = null;
            }
            activeAnchor = null;
        }

        private void showDropdown(Element anchor){
            Button but;

            if(anchor instanceof Button tab) but = tab;
            else but = null;

            // 如果已经有打开的下拉，先安排关闭（下一帧生效）
            if(activePopup != null){
                if(but != null) but.setChecked(false);
                closeDropdownDeferred();
                // 若点的是同一个 anchor，则本次只做关闭，不重新打开
                if(activeAnchor == anchor) return;
            }

            String[] opts = prov != null ? prov.get() : values;
            if(opts == null || opts.length == 0) return;

            // ---- 遮罩 ----
            Table overlay = new Table();
            overlay.setFillParent(true);
            overlay.touchable = Touchable.enabled;
            overlay.addListener(new InputListener(){
                @Override
                public boolean touchDown(InputEvent event, float x, float y, int pointer, KeyCode button){
                    // 不在当前事件中直接移除自己，而是延迟关闭
                    if(but != null) but.setChecked(false);
                    closeDropdownDeferred();
                    return true;
                }
            });

            // ---- 选项列表 ----
            float w = Math.max(220f, anchor.getWidth());
            Table popup = new Table(Styles.flatOver);
            for(String opt : opts){
                popup.button(opt, Styles.squareTogglet, () -> {
                    Core.settings.put(name, opt);
                    if(but != null) but.setChecked(false);
                    closeDropdownDeferred();
                }).size(w, 42).pad(2f).row();
            }

            // 先加入 Scene，再设置位置（pack 需要知道布局）
            Core.scene.add(overlay);
            Core.scene.add(popup);
            activePopup = popup;
            activeOverlay = overlay;
            activeAnchor = anchor;

            popup.pack();
            Vec2 pos = anchor.localToStageCoordinates(new Vec2(0, 0));
            popup.setPosition(pos.x, pos.y - popup.getHeight());
        }
    }

    private static class ButtonSetting extends SettingsMenuDialog.SettingsTable.Setting {
        Runnable run;
        public ButtonSetting(String name, Runnable run) {
            super(name);
            this.run = run;
        }

        @Override
        public void add(SettingsMenuDialog.SettingsTable table) {
            this.addDesc(table.add(Elem.newButton(title, run)).minWidth(Math.min(330f, Core.graphics.getWidth() / 1.2f / Scl.scl(1f))).fillX().height(45f).left().padTop(7f).get());
            table.row();
        }
    }
}
