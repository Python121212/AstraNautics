package com.astranautics;

import com.astranautics.network.ModNetwork;
import com.astranautics.registry.ModBlocks;
import com.astranautics.registry.ModCreativeTabs;
import com.astranautics.registry.ModItems;
import com.mojang.logging.LogUtils;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;

/**
 * AstraNautics のエントリポイント。
 *
 * <p>Phase 0（読み込み確認用スタブ）: このバージョンでは MOD が正常にロードされること、
 * および 1,504 ブロック高のテスト用ディメンションが生成できることだけを目的とする。</p>
 *
 * <p>方針（docs/DESIGN.md 参照）:
 * <ul>
 *   <li>単位系は SI（kg / N / m / s）</li>
 *   <li>物理は完全自作（逐次インパルス法）</li>
 *   <li>マルチプレイ対応・物理はサーバー権威</li>
 * </ul>
 */
@Mod(AstraNautics.MOD_ID)
public final class AstraNautics {

    public static final String MOD_ID = "astranautics";
    public static final Logger LOGGER = LogUtils.getLogger();

    public AstraNautics() {
        IEventBus modEventBus = FMLJavaModLoadingContext.get().getModEventBus();

        modEventBus.addListener(this::commonSetup);
        modEventBus.addListener(this::clientSetup);

        // レジストリ（ブロック / アイテム / クリエイティブタブ）
        ModBlocks.register(modEventBus);
        ModItems.register(modEventBus);
        ModCreativeTabs.register(modEventBus);

        // サーバー → クライアントの同期チャンネル（両サイドで登録する）
        ModNetwork.register();

        LOGGER.info("[AstraNautics] コンストラクタ完了 (mod_id={})", MOD_ID);
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        // 両サイド共通の初期化。Phase 0 ではログのみ。
        LOGGER.info("[AstraNautics] 共通初期化: units=SI(kg/N/m/s), physics=custom, sync=server-authoritative");
    }

    private void clientSetup(final FMLClientSetupEvent event) {
        // クライアント側初期化。Phase 1 以降でレンダラ登録などを行う。
        LOGGER.info("[AstraNautics] クライアント初期化完了");
    }
}
