package dev.streamsreflowing.fabric.client;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import dev.streamsreflowing.compat.streamscontrol.client.StreamsUnifiedConfigScreen;

public final class StreamsModMenu implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return StreamsUnifiedConfigScreen::new;
    }
}

