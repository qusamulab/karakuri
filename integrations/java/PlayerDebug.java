package example;

import android.content.Context;
import io.github.qusamulab.karakuri.GameApi;
import io.github.qusamulab.karakuri.GameLink;

/** Construct on Android's main thread in a debug build. Use the same thread for all calls. */
public final class PlayerDebug implements AutoCloseable {
    private final GameApi api = new GameApi();

    public PlayerDebug() {
        api.register("coins", "Coins", "INT", "10", "Inventory");
        api.register("pet", "Pet", "STRING", "Tama", "Player");
    }

    public int coins() { return Integer.parseInt(api.get("coins")); }
    public void collect(int amount) { api.put("coins", Integer.toString(coins() + amount)); }
    public String snapshot() { return api.snapshot(); }
    public void onPermissionChosen(Context context, boolean allowEdits) {
        GameLink.allow(context, api.getSession(), allowEdits);
    }
    public void disconnect() { GameLink.revoke(); }
    @Override public void close() { disconnect(); api.close(); }
}
