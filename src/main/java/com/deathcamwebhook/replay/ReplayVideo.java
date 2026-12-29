package com.deathcamwebhook.replay;

import com.deathcamwebhook.VideoSource;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.awt.image.Raster;
import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.runelite.api.Client;
import net.runelite.client.callback.ClientThread;

/** Redraws a recorded clip in 3D, one video frame at a time. */
public final class ReplayVideo implements VideoSource {
  private static final Color SHADE = new Color(0, 0, 0, 0xA0);
  private static final int[] RGB_MASKS = {0xff0000, 0xff00, 0xff};
  private final ReplayClip clip;
  private final ReplayScene scene;
  private final ReplayRaster raster = new ReplayRaster();
  private final BufferedImage image;
  private final Font font;
  private final int fps;

  private ReplayVideo(ReplayClip clip, int fps, Font font) {
    this.clip = clip;
    this.fps = fps;
    this.font = font;
    scene = new ReplayScene(clip);
    // Text is drawn straight onto the renderer's own pixels
    image = new BufferedImage(new java.awt.image.DirectColorModel(24, 0xff0000, 0xff00, 0xff),
        Raster.createPackedRaster(new DataBufferInt(raster.rgb, raster.rgb.length),
            ReplayRaster.WIDTH, ReplayRaster.HEIGHT, ReplayRaster.WIDTH, RGB_MASKS, null), false, null);
  }

  /**
   * Collects models from the game's cache, a couple of milliseconds per tick on the game thread, then hands over
   * the video on the worker. Gives null if the player's model could not be loaded.
   */
  public static void load(ReplayClip clip, boolean followCamera, int fps, Font font, Client client, ClientThread game,
      FrameTimer cost, Executor worker, BooleanSupplier running, Consumer<ReplayVideo> done) {
    clip.followCamera = followCamera;
    worker.execute(() -> {
      ReplayVideo video = new ReplayVideo(clip, fps, font);
      CacheRequest request = video.scene.assets();
      game.invokeLater(() -> {
        AssetJob job = new AssetJob(client, new SceneAssets(video.scene, worker, running, () -> {
          video.scene.prepareFlights();
          done.accept(video.scene.hasPlayerModel() ? video : null);
        }), request);
        game.invokeLater(() -> cost.time(job));
      });
    });
  }

  /** Runs a step and records how long it held up the game. */
  public interface FrameTimer {
    boolean time(BooleanSupplier step);
  }

  @Override public int width() { return ReplayRaster.WIDTH; }

  @Override public int height() { return ReplayRaster.HEIGHT; }

  @Override public int count() { return Math.max(1, (clip.duration - clip.availableFrom) * fps / 1000); }

  @Override public void read(int index, int[] argb) {
    int time = (int) Math.min(clip.duration, clip.availableFrom + index * 1000L / fps);
    scene.renderPixels(raster, time);
    caption(time);
    System.arraycopy(raster.rgb, 0, argb, 0, argb.length);
  }

  private void caption(int time) {
    ReplayCapture.State state = clip.frames.get(clip.frameAt(time)).state;
    Graphics2D g = image.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    g.setFont(font);
    FontMetrics fm = g.getFontMetrics();
    int pad = fm.getHeight() / 3, bar = fm.getHeight() + pad * 2;
    int baseline = ReplayRaster.HEIGHT - bar + pad + fm.getAscent();
    g.setColor(SHADE);
    g.fillRect(0, ReplayRaster.HEIGHT - bar, ReplayRaster.WIDTH, bar);
    String hp = "HP " + state.hp + "/" + state.max_hp;
    g.setColor(new Color(0xFF5B4A));
    g.drawString(hp, pad * 2, baseline);
    g.setColor(new Color(0x7FD6FF));
    g.drawString("Prayer " + state.prayer, pad * 6 + fm.stringWidth(hp), baseline);
    double seconds = (time - clip.eventTime()) / 1000.0;
    String clock = String.format(Locale.ROOT, "%+.1fs", seconds);
    g.setColor(Color.WHITE);
    g.drawString(clock, ReplayRaster.WIDTH - pad * 2 - fm.stringWidth(clock), baseline);
    g.dispose();
  }
}
