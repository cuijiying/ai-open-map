package com.aomap.geo.export;

import java.io.IOException;

@FunctionalInterface
public interface ExportConsumer {

    void accept(ExportFeature feature) throws IOException;
}
