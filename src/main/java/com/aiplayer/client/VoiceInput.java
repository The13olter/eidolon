package com.aiplayer.client;

import com.aiplayer.AiPlayerMod;
import com.aiplayer.VoiceClipPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.TargetDataLine;
import java.io.ByteArrayOutputStream;
import java.util.ArrayDeque;

/**
 * Client-side microphone capture with simple voice activity detection.
 * Audio is captured only when the server says speech recognition is available
 * and the player is not muted; a clip is sent after speech followed by a short
 * pause. Raw audio is converted to 16 kHz 16-bit mono little-endian PCM.
 */
public final class VoiceInput {
	private static final int TARGET_RATE = 16000;
	private static final int FRAME_MS = 20;
	private static final Object LOCK = new Object();

	private static volatile boolean serverEnabled;
	private static volatile boolean muted;
	private static volatile boolean running;
	private static volatile int generation;
	private static TargetDataLine currentLine;
	private static Thread worker;
	private static boolean micErrorReported;

	private VoiceInput() {
	}

	public static void setServerEnabled(boolean enabled) {
		serverEnabled = enabled;
		if (enabled) {
			if (!muted) {
				start();
			}
		} else {
			stop();
		}
	}

	public static boolean isMuted() {
		return muted;
	}

	/** Toggles mute; returns the new muted state. */
	public static boolean toggleMute() {
		muted = !muted;
		if (muted) {
			stop();
		} else if (serverEnabled) {
			start();
		}
		return muted;
	}

	private static void start() {
		synchronized (LOCK) {
			if (running) {
				return;
			}
			running = true;
			final int gen = ++generation;
			Thread thread = new Thread(() -> captureLoop(gen), "eidolon-voice-input");
			thread.setDaemon(true);
			worker = thread;
			thread.start();
		}
	}

	private static void stop() {
		synchronized (LOCK) {
			running = false;
			generation++;
			worker = null;
			TargetDataLine line = currentLine;
			currentLine = null;
			if (line != null) {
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
	}

	private static AudioFormat chooseFormat() {
		for (int rate : new int[]{16000, 48000, 44100}) {
			AudioFormat format = new AudioFormat(rate, 16, 1, true, false);
			if (AudioSystem.isLineSupported(new DataLine.Info(TargetDataLine.class, format))) {
				return format;
			}
		}
		return new AudioFormat(16000, 16, 1, true, false);
	}

	private static void captureLoop(int gen) {
		TargetDataLine line = null;
		try {
			AudioFormat format = chooseFormat();
			DataLine.Info info = new DataLine.Info(TargetDataLine.class, format);
			line = (TargetDataLine) AudioSystem.getLine(info);
			line.open(format, Math.max(4096, (int) format.getSampleRate() * 2));
			synchronized (LOCK) {
				if (!running || generation != gen) {
					return;
				}
				currentLine = line;
			}
			line.start();
			int nativeRate = (int) Math.round(format.getSampleRate());
			int chunkBytes = Math.max(2, (nativeRate * FRAME_MS / 1000) * 2);
			chunkBytes -= chunkBytes % 2;
			byte[] chunk = new byte[chunkBytes];

			ArrayDeque<byte[]> preroll = new ArrayDeque<>();
			ByteArrayOutputStream clip = null;
			boolean recording = false;
			int silenceMs = 0;
			int speechMs = 0;
			int totalMs = 0;
			double noiseFloor = 350.0;
			boolean ttsWasPlaying = false;
			int interruptMs = 0;

			while (running && generation == gen && !muted && serverEnabled) {
				int read = 0;
				while (read < chunk.length) {
					int n = line.read(chunk, read, chunk.length - read);
					if (n <= 0) {
						break;
					}
					read += n;
				}
				if (read < chunk.length) {
					if (!running || generation != gen) {
						break;
					}
					continue;
				}
				byte[] pcm16 = resampleTo16k(chunk, nativeRate);
				double rms = rms(chunk);
				double threshold = Math.max(300.0, noiseFloor * 2.8);

				// While the AI is speaking through TTS, the microphone is suppressed
				// silently (no chat message). Loud sustained speech interrupts playback,
				// then that same speech is recorded and recognised normally.
				if (TtsAudioPlayer.isPlaying()) {
					if (!ttsWasPlaying) {
						ttsWasPlaying = true;
						interruptMs = 0;
						recording = false;
						clip = null;
						silenceMs = 0;
						speechMs = 0;
						totalMs = 0;
						preroll.clear();
					}
					preroll.addLast(pcm16);
					while (preroll.size() > 8) {
						preroll.removeFirst();
					}
					double interruptThreshold = Math.max(700.0, noiseFloor * 4.0);
					if (rms > interruptThreshold) {
						interruptMs += FRAME_MS;
					} else {
						interruptMs = Math.max(0, interruptMs - FRAME_MS);
					}
					if (interruptMs >= 250) {
						AiPlayerMod.LOGGER.info("Voice input interrupted TTS playback");
						TtsAudioPlayer.stopCurrent();
						ttsWasPlaying = false;
						interruptMs = 0;
						recording = true;
						clip = new ByteArrayOutputStream();
						for (byte[] pre : preroll) {
							clip.write(pre, 0, pre.length);
						}
						preroll.clear();
						silenceMs = 0;
						speechMs = FRAME_MS * 2;
						totalMs = 0;
					}
					continue;
				} else if (ttsWasPlaying) {
					ttsWasPlaying = false;
					interruptMs = 0;
					recording = false;
					clip = null;
					silenceMs = 0;
					speechMs = 0;
					totalMs = 0;
					preroll.clear();
				}

				if (!recording) {
					preroll.addLast(pcm16);
					while (preroll.size() > 8) {
						preroll.removeFirst();
					}
					if (rms > threshold) {
						recording = true;
						clip = new ByteArrayOutputStream();
						for (byte[] pre : preroll) {
							clip.write(pre, 0, pre.length);
						}
						preroll.clear();
						silenceMs = 0;
						speechMs = FRAME_MS;
						totalMs = 0;
					} else {
						noiseFloor = Math.clamp(noiseFloor * 0.95 + rms * 0.05, 80.0, 2500.0);
					}
				} else {
					clip.write(pcm16, 0, pcm16.length);
					totalMs += FRAME_MS;
					if (rms > threshold) {
						speechMs += FRAME_MS;
						silenceMs = 0;
					} else {
						silenceMs += FRAME_MS;
					}
					if ((silenceMs >= 700 && speechMs >= 200) || totalMs >= 15000) {
						byte[] data = clip.toByteArray();
						recording = false;
						clip = null;
						if (data.length >= 3200) {
							sendClip(data);
						}
					}
				}
			}
		} catch (Throwable t) {
			if (running && generation == gen) {
				AiPlayerMod.LOGGER.warn("Microphone capture failed: {}", t.getMessage());
				reportMicError();
			}
		} finally {
			if (line != null) {
				try {
					line.stop();
				} catch (Throwable ignored) {
				}
				try {
					line.close();
				} catch (Throwable ignored) {
				}
			}
			synchronized (LOCK) {
				if (generation == gen) {
					currentLine = null;
					running = false;
					worker = null;
				}
			}
		}
	}

	private static void sendClip(byte[] pcm) {
		Minecraft mc = Minecraft.getInstance();
		mc.execute(() -> {
			if (mc.player == null || mc.getConnection() == null) {
				return;
			}
			try {
				if (ClientPlayNetworking.canSend(VoiceClipPayload.TYPE)) {
					ClientPlayNetworking.send(new VoiceClipPayload(pcm));
				}
			} catch (Throwable t) {
				AiPlayerMod.LOGGER.debug("Could not send voice clip", t);
			}
		});
	}

	private static void reportMicError() {
		if (micErrorReported) {
			return;
		}
		micErrorReported = true;
		Minecraft mc = Minecraft.getInstance();
		mc.execute(() -> {
			if (mc.player != null) {
				mc.player.displayClientMessage(
						Component.literal("未检测到可用的麦克风，语音识别不可用")
								.withStyle(net.minecraft.ChatFormatting.RED),
						false);
			}
		});
	}

	private static byte[] resampleTo16k(byte[] input, int nativeRate) {
		if (nativeRate == TARGET_RATE) {
			return input;
		}
		int inSamples = input.length / 2;
		int outSamples = Math.max(1, (int) ((long) inSamples * TARGET_RATE / nativeRate));
		byte[] out = new byte[outSamples * 2];
		for (int i = 0; i < outSamples; i++) {
			int src = (int) ((long) i * nativeRate / TARGET_RATE);
			if (src >= inSamples) {
				src = inSamples - 1;
			}
			short sample = (short) ((input[src * 2] & 0xFF) | (input[src * 2 + 1] << 8));
			out[i * 2] = (byte) (sample & 0xFF);
			out[i * 2 + 1] = (byte) ((sample >> 8) & 0xFF);
		}
		return out;
	}

	private static double rms(byte[] data) {
		int samples = data.length / 2;
		if (samples == 0) {
			return 0.0;
		}
		double sum = 0.0;
		for (int i = 0; i < samples; i++) {
			short sample = (short) ((data[i * 2] & 0xFF) | (data[i * 2 + 1] << 8));
			sum += (double) sample * sample;
		}
		return Math.sqrt(sum / samples);
	}
}
