package com.geosrf.server.storage;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.MalformedURLException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

@Service
@ConditionalOnProperty(name = "storage.type", havingValue = "local")
public class FileSystemStorageService implements StorageService {

    private final Path rootLocation = Paths.get("storage-uploads");

    public FileSystemStorageService() {
        try {
            Files.createDirectories(rootLocation);
        } catch (IOException e) {
            throw new RuntimeException("Could not initialize storage location", e);
        }
    }

    @Override
    public String store(MultipartFile file, String keyPrefix) throws IOException {
        String filename = file.getOriginalFilename();
        if (file.isEmpty()) {
            throw new IOException("Failed to store empty file " + filename);
        }
        if (filename.contains("..")) {
            // This is a security check
            throw new IOException(
                    "Cannot store file with relative path outside current directory "
                            + filename);
        }

        String uniqueFilename = UUID.randomUUID() + "-" + filename;
        Path destinationFile = this.rootLocation.resolve(
                Paths.get(uniqueFilename))
                .normalize().toAbsolutePath();
        
        if (!destinationFile.getParent().equals(this.rootLocation.toAbsolutePath())) {
            // This is a security check
            throw new IOException(
                    "Cannot store file outside current directory.");
        }

        try (var inputStream = file.getInputStream()) {
            Files.copy(inputStream, destinationFile,
                    StandardCopyOption.REPLACE_EXISTING);
        }
        
        return "local:" + uniqueFilename;
    }

    @Override
    public void delete(String key) {
        if (key.startsWith("local:")) {
            key = key.substring(6);
        }
        try {
            Files.deleteIfExists(this.rootLocation.resolve(key));
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    @Override
    public Resource getResource(String key) {
        if (key.startsWith("local:")) {
            key = key.substring(6);
        }
        try {
            Path file = rootLocation.resolve(key);
            Resource resource = new UrlResource(file.toUri());
            if (resource.exists() || resource.isReadable()) {
                return resource;
            } else {
                throw new RuntimeException("Could not read file: " + key);
            }
        } catch (MalformedURLException e) {
            throw new RuntimeException("Could not read file: " + key, e);
        }
    }

    @Override
    public void downloadToLocalFile(String key, Path dest) throws IOException {
        if (key.startsWith("local:")) key = key.substring(6);
        Path source = rootLocation.resolve(key).normalize().toAbsolutePath();
        Files.createDirectories(dest.getParent());
        Files.copy(source, dest, StandardCopyOption.REPLACE_EXISTING);
    }
}
