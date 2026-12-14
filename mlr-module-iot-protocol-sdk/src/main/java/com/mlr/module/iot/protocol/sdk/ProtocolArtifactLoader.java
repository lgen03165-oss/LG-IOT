package com.mlr.module.iot.protocol.sdk;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.regex.Pattern;

/** 从部署人员预装的可信目录加载经校验的自包含协议 JAR。 */
public final class ProtocolArtifactLoader {

    private static final Pattern JAR_NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,195}\\.jar");
    private static final Pattern SHA256 = Pattern.compile("[a-fA-F0-9]{64}");

    private final Path directory;

    /** 目录可以在首次加载前由部署人员挂载。平台发布仅传文件名和摘要。 */
    public ProtocolArtifactLoader(Path directory) {
        this.directory = Objects.requireNonNull(directory).toAbsolutePath().normalize();
    }

    /**
     * 校验文件名、摘要、驱动编码和制品版本，返回独占类加载器。
     * 调用方负责在连接退出或离线解析结束后释放返回值。
     */
    public LoadedProtocol load(String artifactKey, String sha256, String driverKey, String version) throws IOException {
        if (artifactKey == null || !JAR_NAME.matcher(artifactKey).matches()
                || sha256 == null || !SHA256.matcher(sha256).matches()) {
            throw new IllegalArgumentException("协议制品文件名或 SHA-256 无效");
        }
        Path root = directory.toRealPath();
        Path source = root.resolve(artifactKey).normalize();
        if (!root.equals(source.getParent()) || !Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("部署目录中缺少已登记的协议 JAR");
        }

        // 先校验副本再从同一副本加载，部署期间替换原文件也不会改变正在运行的字节。
        Path snapshot = Files.createTempFile("mlr-iot-protocol-", ".jar");
        URLClassLoader loader = null;
        try {
            MessageDigest digest = newSha256();
            try (InputStream input = new DigestInputStream(Files.newInputStream(source, LinkOption.NOFOLLOW_LINKS),
                    digest)) {
                Files.copy(input, snapshot, StandardCopyOption.REPLACE_EXISTING);
            }
            if (!MessageDigest.isEqual(HexFormat.of().parseHex(sha256), digest.digest())) {
                throw new IllegalArgumentException("协议 JAR 的 SHA-256 与发布记录不一致");
            }
            verifySelfContained(snapshot);
            loader = new URLClassLoader(new URL[]{snapshot.toUri().toURL()}, new SdkClassLoader());
            List<ServiceLoader.Provider<ProtocolDriver>> providers =
                    ServiceLoader.load(ProtocolDriver.class, loader).stream().toList();
            if (providers.size() != 1 || providers.getFirst().type().getClassLoader() != loader) {
                throw new IllegalArgumentException("协议 JAR 必须登记本制品中的唯一驱动入口");
            }
            ProtocolDriver driver = providers.getFirst().get();
            if (!Objects.equals(driverKey, driver.getDriverKey()) || !Objects.equals(version, driver.getVersion())) {
                throw new IllegalArgumentException("协议 JAR 的驱动编码或版本与发布记录不一致");
            }
            return new LoadedProtocol(driver, loader, snapshot);
        } catch (IOException | RuntimeException | ServiceConfigurationError | LinkageError failure) {
            try {
                if (loader != null) {
                    loader.close();
                }
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            try {
                Files.deleteIfExists(snapshot);
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            if (failure instanceof ServiceConfigurationError || failure instanceof LinkageError) {
                throw new IOException("无法初始化协议驱动", failure);
            }
            throw failure;
        }
    }

    private static void verifySelfContained(Path snapshot) throws IOException {
        try (JarFile jar = new JarFile(snapshot.toFile())) {
            Manifest manifest = jar.getManifest();
            if (jar.getJarEntry("META-INF/INDEX.LIST") != null
                    || (manifest != null && manifest.getMainAttributes().containsKey(Attributes.Name.CLASS_PATH))) {
                throw new IllegalArgumentException("协议 JAR 禁止引用制品以外的类路径");
            }
        }
    }

    private static MessageDigest newSha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("当前 JVM 缺少 SHA-256 支持", failure);
        }
    }

    /** 插件与宿主只共享 JDK 和 SDK 接口，避免命中网关内置驱动或框架类。 */
    private static final class SdkClassLoader extends ClassLoader {
        private SdkClassLoader() {
            super(ClassLoader.getPlatformClassLoader());
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (name.startsWith("com.mlr.module.iot.protocol.sdk.")) {
                return ProtocolDriver.class.getClassLoader().loadClass(name);
            }
            return super.loadClass(name, resolve);
        }
    }
}
