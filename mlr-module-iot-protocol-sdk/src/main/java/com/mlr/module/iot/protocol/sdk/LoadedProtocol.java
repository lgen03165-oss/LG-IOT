package com.mlr.module.iot.protocol.sdk;

import java.io.IOException;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;

/** 经验证的驱动及其类加载器。关闭之前须停止所有使用该驱动的连接。 */
public final class LoadedProtocol implements AutoCloseable {

    private final ProtocolDriver driver;
    private final URLClassLoader loader;
    private final Path snapshot;

    LoadedProtocol(ProtocolDriver driver, URLClassLoader loader, Path snapshot) {
        this.driver = driver;
        this.loader = loader;
        this.snapshot = snapshot;
    }

    /** 返回加载自当前制品的协议入口。 */
    public ProtocolDriver getDriver() {
        return driver;
    }

    /** 释放驱动读取的 JAR 句柄并清理已校验的本地副本。 */
    @Override
    public void close() throws IOException {
        try {
            loader.close();
        } finally {
            Files.deleteIfExists(snapshot);
        }
    }
}
