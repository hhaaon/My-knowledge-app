package com.knowledge.app.picture;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.stream.ImageOutputStream;

import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Draws with FLUX.2 klein 4B in stable-diffusion.cpp, both free for commercial use. It is started for each picture and
 * ends afterwards, so it holds no graphics memory in between.
 */
@Component
class PictureEngine {
    /** The message is meant for the user. */
    static class PictureException extends RuntimeException {
        PictureException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private static final int TIMEOUT_MINUTES = 10;
    /** One look for the whole library, matching the app's own colours. */
    private static final String STYLE = " Minimalist editorial illustration, soft gouache texture, simple shapes, plenty of "
            + "empty space, muted palette of warm cream, deep green and a touch of gold. No text.";

    private final Path folder;
    private volatile Process running;

    PictureEngine(@Value("${knowledge.pictures.folder}") Path folder) {
        this.folder = folder.toAbsolutePath();
    }

    boolean installed() {
        return List.of(program(), model("flux.gguf"), model("encoder.gguf"), model("vae.safetensors")).stream()
                .allMatch(Files::isRegularFile);
    }

    /** @return a JPEG */
    byte[] draw(String scene) {
        Path png = folder.resolve("picture.png");
        Path log = folder.resolve("last-run.log");
        try {
            Files.deleteIfExists(png);
            Process process = new ProcessBuilder(command(scene, png, ThreadLocalRandom.current().nextInt(Integer.MAX_VALUE)))
                    .directory(program().getParent().toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
            running = process;
            if (!process.waitFor(TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
                process.destroyForcibly().waitFor();
                throw new PictureException("Drawing took longer than " + TIMEOUT_MINUTES + " minutes and was stopped.", null);
            }
            if (process.exitValue() != 0 || !Files.exists(png)) {
                throw new PictureException("The picture could not be drawn. The reason is in " + log + ".", null);
            }
            return jpeg(png.toFile());
        } catch (IOException e) {
            throw new PictureException("The picture could not be drawn: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new PictureException("The app was closed while drawing.", e);
        } finally {
            running = null;
        }
    }

    List<String> command(String scene, Path output, int seed) {
        return List.of(program().toString(),
                "--diffusion-model", model("flux.gguf").toString(),
                "--llm", model("encoder.gguf").toString(),
                "--vae", model("vae.safetensors").toString(),
                "-p", plain(scene) + STYLE,
                "--steps", "4", "--cfg-scale", "1.0", "--sampling-method", "euler",
                "-W", "768", "-H", "512", "--seed", String.valueOf(seed),
                // For cards with little memory: each part is loaded only while it is needed.
                "--offload-to-cpu", "--attn-type", "off,diffusion=flash", "--vae-tiling",
                "-o", output.toString());
    }

    /** Only signs that Windows passes to a program unchanged. */
    private static String plain(String scene) {
        return scene.replaceAll("[^A-Za-z0-9 ,.;:'()-]+", " ").replaceAll("\\s+", " ").strip();
    }

    static byte[] jpeg(File file) throws IOException {
        BufferedImage source = ImageIO.read(file);
        if (source == null) throw new IOException("the file is not a picture");
        var image = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_RGB);
        var canvas = image.createGraphics();
        canvas.drawImage(source, 0, 0, Color.WHITE, null);
        canvas.dispose();
        var writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        var bytes = new ByteArrayOutputStream();
        try (ImageOutputStream out = ImageIO.createImageOutputStream(bytes)) {
            ImageWriteParam quality = writer.getDefaultWriteParam();
            quality.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            quality.setCompressionQuality(0.88f);
            writer.setOutput(out);
            writer.write(null, new IIOImage(image, null, null), quality);
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }

    private Path program() {
        return folder.resolve("engine").resolve("sd-cli.exe");
    }

    private Path model(String name) {
        return folder.resolve("models").resolve(name);
    }

    @PreDestroy
    void stop() {
        Process process = running;
        if (process != null) process.destroyForcibly();
    }
}
