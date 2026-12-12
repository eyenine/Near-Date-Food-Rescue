package org.mcfb.rescueroute.data;

import org.springframework.stereotype.Component;

/** Holds the loaded snapshot; reload() re-reads the exports (e.g. after a fresh export is dropped in). */
@Component
public class DataRepository {
    private final DataLoader loader;
    private volatile DataSet data;
    private volatile String loadError;

    public DataRepository(DataLoader loader) {
        this.loader = loader;
        reload();
    }

    public synchronized void reload() {
        try {
            data = loader.load();
            loadError = null;
        } catch (DataLoadException e) {
            loadError = e.getMessage();
        }
    }

    public DataSet get() {
        if (data == null) throw new DataLoadException(loadError == null ? "Data not loaded." : loadError);
        return data;
    }

    public String loadError() { return loadError; }
}
