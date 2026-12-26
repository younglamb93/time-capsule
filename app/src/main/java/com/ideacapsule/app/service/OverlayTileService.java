package com.ideacapsule.app.service;

import android.provider.Settings;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

import com.ideacapsule.app.R;
import com.ideacapsule.app.util.Preferences;

/** Quick settings tile that summons the floating panel when the edge handle is turned off. */
public final class OverlayTileService extends TileService {
    @Override
    public void onStartListening() {
        super.onStartListening();
        updateTile();
    }

    @Override
    public void onClick() {
        super.onClick();
        if (!Settings.canDrawOverlays(this)) {
            updateTile();
            return;
        }
        Preferences.get(this).edit().putBoolean(Preferences.OVERLAY_ENABLED, true).apply();
        OverlayService.start(this, OverlayService.ACTION_TOGGLE);
        updateTile();
    }

    private void updateTile() {
        Tile tile = getQsTile();
        if (tile == null) return;
        boolean usable = Settings.canDrawOverlays(this);
        tile.setState(usable ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setLabel(getString(R.string.app_name));
        tile.setSubtitle(getString(R.string.overlay_tile_subtitle));
        tile.updateTile();
    }
}
