package com.aiplayer.client;

import com.aiplayer.AiPlayerMod;
import com.aiplayer.TtsPayload;
import javazoom.jl.player.Player;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.SourceDataLine;
import java.io.ByteArrayInputStream;

/**
 * Plays short TTS clips in pure Java; no native code, no GPU.
 * Supports MP3 (Edge TTS / OpenAI-style API), WAV (DeepSeek TTS) and raw PCM.
 * Tracks the active playback so it can be interrupted when the player speaks.
 */
public final class TtsAudioPlayer {
	private static final Object LOCK = new Object();
	private static volatile Playback active;

	private TtsAudioPlayer() {
	}

	/** True while a TTS clip is currently playing. */
	public static boolean isPlaying() {
		return active != null;
	}

	/** Stops the clip that is currently playing (if any). */
	public static void stopCurrent() {
		Playback playback;
		synchronized (LOCK) {
			playback = active;
			active = null;
		}
		if (playback != null) {
			playback.stop();
		}
	}

	public static void play(byte[] audio, byte format) {
		if (audio == null || audio.length == 0) {
			return;
		}
		Playback playback = new Playback();
		Playback previous;
		synchronized (LOCK) {
			previous = active;
			active = playback;
		}
		if (previous != null) {
			previous.stop();
		}
		Thread thread = new Thread(() -> {
			try {
				if (format == TtsPayload.FORMAT_WAV) {
					playWav(audio, playback);
				} else if (format == TtsPayload.FORMAT_PCM_24K_MONO_16) {
					playPcm(audio, new AudioFormat(24000, 16, 1, true, false), playback);
				} else {
					playMp3(audio, playback);
				}
			} catch (Throwable t) {
				if (!playback.cancelled) {
					AiPlayerMod.LOGGER.warn("TTS playback failed (format {})", format, t);
				}
			} finally {
				synchronized (LOCK) {
					if (active == playback) {
						active = null;
					}
				}
			}
		}, "eidolon-tts-audio");
		thread.setDaemon(true);
		thread.start();
	}

	private static void playMp3(byte[] mp3, Playback playback) {
		try {
			playMp3Once(mp3, playback, true);
		} catch (Throwable first) {
			if (playback.cancelled) {
				return;
			}
			AiPlayerMod.LOGGER.warn("TTS playback with buffered device failed, retrying default", first);
			try {
				playMp3Once(mp3, playback, false);
			} catch (Throwable second) {
				if (!playback.cancelled) {
					AiPlayerMod.LOGGER.warn("TTS playback failed", second);
				}
			}
		}
	}

	private static void playMp3Once(byte[] mp3, Playback playback, boolean buffered) throws Exception {
		if (playback.cancelled) {
			return;
		}
		try (ByteArrayInputStream input = new ByteArrayInputStream(mp3)) {
			Player player;
			if (buffered) {
				PcmAudioDevice device = new PcmAudioDevice();
				playback.device = device;
				player = new Player(input, device);
			} else {
				player = new Player(input);
			}
			playback.mp3Player = player;
			if (playback.cancelled) {
				try {
					player.close();
				} catch (Throwable ignored) {
				}
				return;
			}
			try {
				player.play();
			} finally {
				try {
					player.close();
				} catch (Throwable ignored) {
				}
			}
		}
	}

	private static void playWav(byte[] wav, Playback playback) throws Exception {
		if (playback.cancelled) {
			return;
		}
		try (AudioInputStream source = AudioSystem.getAudioInputStream(new ByteArrayInputStream(wav))) {
			AudioFormat src = source.getFormat();
			AudioFormat target = new AudioFormat(
					AudioFormat.Encoding.PCM_SIGNED,
					src.getSampleRate(),
					16,
					Math.max(1, src.getChannels()),
					Math.max(1, src.getChannels()) * 2,
					src.getSampleRate(),
					false);
			AudioInputStream pcmStream = src.matches(target)
					? source
					: AudioSystem.getAudioInputStream(target, source);
			byte[] pcm;
			try {
				pcm = pcmStream.readAllBytes();
			} finally {
				if (pcmStream != source) {
					pcmStream.close();
				}
			}
			if (pcm.length > 0 && !playback.cancelled) {
				playPcm(pcm, target, playback);
			}
		}
	}

	private static void playPcm(byte[] pcm, AudioFormat format, Playback playback) throws Exception {
		if (playback.cancelled) {
			return;
		}
		DataLine.Info info = new DataLine.Info(SourceDataLine.class, format);
		SourceDataLine line = (SourceDataLine) AudioSystem.getLine(info);
		playback.line = line;
		try {
			line.open(format, Math.max(16384, format.getFrameSize() * 4096));
			if (playback.cancelled) {
				return;
			}
			line.start();
			int offset = 0;
			while (offset < pcm.length && !playback.cancelled) {
				int written = line.write(pcm, offset, Math.min(4096, pcm.length - offset));
				if (written <= 0) {
					break;
				}
				offset += written;
			}
			if (!playback.cancelled) {
				line.drain();
			}
		} finally {
			try {
				line.stop();
			} catch (Throwable ignored) {
			}
			try {
				line.close();
			} catch (Throwable ignored) {
			}
		}
	}

	private static final class Playback {
		volatile boolean cancelled;
		volatile SourceDataLine line;
		volatile Player mp3Player;
		volatile PcmAudioDevice device;

		void stop() {
			cancelled = true;
			PcmAudioDevice d = device;
			if (d != null) {
				d.abort();
			}
			SourceDataLine l = line;
			if (l != null) {
				try {
					l.stop();
				} catch (Throwable ignored) {
				}
				try {
					l.close();
				} catch (Throwable ignored) {
				}
			}
			Player p = mp3Player;
			if (p != null) {
				try {
					p.close();
				} catch (Throwable ignored) {
				}
			}
		}
	}
}
