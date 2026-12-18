package com.aiplayer.client;

import javazoom.jl.decoder.Decoder;
import javazoom.jl.decoder.JavaLayerException;
import javazoom.jl.player.AudioDevice;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.SourceDataLine;
import java.io.ByteArrayOutputStream;

/**
 * JLayer's default device streams decoded frames directly into a small audio
 * buffer, which can underrun and crackle on slower Windows machines. Decode the
 * whole short clip first, then play it from one large buffer. Supports abort()
 * so TTS playback can be interrupted when the player starts speaking.
 */
public final class PcmAudioDevice implements AudioDevice {
	private AudioFormat format;
	private ByteArrayOutputStream pcm;
	private volatile boolean closed;
	private volatile boolean aborted;
	private volatile SourceDataLine line;

	@Override
	public void open(Decoder decoder) throws JavaLayerException {
		try {
			format = new AudioFormat(decoder.getOutputFrequency(), 16,
					decoder.getOutputChannels(), true, false);
			pcm = new ByteArrayOutputStream(Math.max(8192,
					decoder.getOutputFrequency() * 2 * Math.max(1, decoder.getOutputChannels())));
			closed = false;
		} catch (Exception e) {
			throw new JavaLayerException("Could not prepare audio buffer", e);
		}
	}

	@Override
	public boolean isOpen() {
		return pcm != null && !closed && !aborted;
	}

	@Override
	public void write(short[] samples, int offset, int length) throws JavaLayerException {
		if (pcm == null || closed || aborted) {
			return;
		}
		for (int i = 0; i < length; i++) {
			short sample = samples[offset + i];
			pcm.write(sample & 0xFF);
			pcm.write((sample >> 8) & 0xFF);
		}
	}

	/** Stops the clip immediately (called from another thread). */
	public void abort() {
		aborted = true;
		SourceDataLine current = line;
		if (current != null) {
			try {
				current.stop();
			} catch (Throwable ignored) {
			}
			try {
				current.close();
			} catch (Throwable ignored) {
			}
		}
	}

	@Override
	public void close() {
		if (closed || aborted || pcm == null || format == null) {
			return;
		}
		closed = true;
		byte[] audio = pcm.toByteArray();
		if (audio.length == 0) {
			return;
		}
		SourceDataLine current = null;
		try {
			DataLine.Info info = new DataLine.Info(SourceDataLine.class, format);
			current = (SourceDataLine) AudioSystem.getLine(info);
			line = current;
			current.open(format, 8192);
			if (aborted) {
				return;
			}
			current.start();
			int offset = 0;
			while (offset < audio.length && !aborted) {
				int written = current.write(audio, offset, Math.min(4096, audio.length - offset));
				if (written <= 0) {
					break;
				}
				offset += written;
			}
			if (!aborted) {
				current.drain();
			}
		} catch (Throwable t) {
			if (!aborted) {
				throw new RuntimeException("Could not play buffered TTS audio", t);
			}
		} finally {
			if (current != null) {
				try {
					current.stop();
				} catch (Throwable ignored) {
				}
				try {
					current.close();
				} catch (Throwable ignored) {
				}
			}
		}
	}

	@Override
	public void flush() {
		// Nothing is streamed before close().
	}

	@Override
	public int getPosition() {
		return 0;
	}
}
