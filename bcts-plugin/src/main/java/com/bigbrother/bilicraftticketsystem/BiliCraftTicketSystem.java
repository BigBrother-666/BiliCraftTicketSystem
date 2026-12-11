package com.bigbrother.bilicraftticketsystem;

import com.bergerkiller.bukkit.tc.TrainCarts;
import com.bergerkiller.bukkit.tc.controller.MinecartGroup;
import com.bergerkiller.bukkit.tc.controller.MinecartGroupStore;
import com.bergerkiller.bukkit.tc.offline.train.OfflineGroupManager;
import com.bergerkiller.bukkit.tc.properties.TrainProperties;
import com.bergerkiller.bukkit.tc.properties.TrainPropertiesStore;
import com.bergerkiller.bukkit.tc.signactions.SignAction;
import com.bigbrother.bctsguardplugin.GuardListeners;
import com.bigbrother.bilicraftticketsystem.config.system.RailwaySystemConfig;
import com.bigbrother.bilicraftticketsystem.deprecated.CustomSignActionStation;
import com.bigbrother.bilicraftticketsystem.deprecated.RailwayRoutesConfig;
import com.bigbrother.bilicraftticketsystem.deprecated.RouteCommand;
import com.bigbrother.bilicraftticketsystem.deprecated.SignActionShowroute;
import com.bigbrother.bilicraftticketsystem.guide.PlatformGuide;
import com.bigbrother.bilicraftticketsystem.listeners.*;
import com.bigbrother.bilicraftticketsystem.oraxen.OraxenLogoPack;
import com.bigbrother.bilicraftticketsystem.menu.items.location.NearestLocItem;
import com.bigbrother.bilicraftticketsystem.database.GeoDatabaseManager;
import com.bigbrother.bilicraftticketsystem.signactions.*;
import com.bigbrother.bilicraftticketsystem.signactions.component.BossbarManager;
import com.bigbrother.bilicraftticketsystem.commands.*;
import com.bigbrother.bilicraftticketsystem.commands.argument.CommandParsers;
import com.bigbrother.bilicraftticketsystem.commands.argument.CommandSuggestions;
import com.bigbrother.bilicraftticketsystem.config.*;
import com.bigbrother.bilicraftticketsystem.config.line.LineConfig;
import com.bigbrother.bilicraftticketsystem.database.TrainDatabaseManager;
import com.bigbrother.bilicraftticketsystem.menu.Menu;
import com.bigbrother.bilicraftticketsystem.route.geograph.GeoRouteEngine;
import com.bigbrother.bilicraftticketsystem.route.geograph.nav.BcLastAdvanceNodeProperty;
import com.bigbrother.bilicraftticketsystem.route.geograph.nav.BcLineIdProperty;
import com.bigbrother.bilicraftticketsystem.route.geograph.nav.BcRouteIndexProperty;
import com.bigbrother.bilicraftticketsystem.route.geograph.nav.BcRouteProperty;
import com.bigbrother.bilicraftticketsystem.route.geograph.nav.BcStartNodeProperty;
import com.bigbrother.bilicraftticketsystem.route.geograph.nav.BcTrainIdProperty;
import com.bigbrother.bilicraftticketsystem.ticket.BCCardInfo;
import com.bigbrother.bilicraftticketsystem.ticket.BCTicketDisplay;
import com.bigbrother.bilicraftticketsystem.web.WebLink;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;
import org.checkerframework.checker.units.qual.C;
import org.incendo.cloud.annotations.AnnotationParser;
import org.incendo.cloud.execution.ExecutionCoordinator;
import org.incendo.cloud.paper.LegacyPaperCommandManager;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

@SuppressWarnings("deprecation")
@Slf4j
@Getter
public final class BiliCraftTicketSystem extends JavaPlugin {
    public static BiliCraftTicketSystem plugin;
    private Economy econ = null;
    private TrainDatabaseManager trainDatabaseManager;
    private GeoDatabaseManager geoDatabaseManager;
    private com.bigbrother.bilicraftticketsystem.web.WebLink webLink;

    private final File geodataDir = new File(this.getDataFolder(), "geojson");

    // 控制牌
    private final CustomSignActionAnnounce customSignActionAnnounce = new CustomSignActionAnnounce();
    private final SignActionBCSpawn signActionBCSpawn = new SignActionBCSpawn();
    private final CustomSignActionSpawn customSignActionSpawn = new CustomSignActionSpawn();
    private final SignActionPlatform signActionPlatform = new SignActionPlatform();
    private final SignActionBcswitcher signActionBcswitcher = new SignActionBcswitcher();
    private final SignActionSlowdown signActionSlowdown = new SignActionSlowdown();
    private final SignActionIsExpress signActionIsExpress = new SignActionIsExpress();
    private final SignActionSwitchLine signActionSwitchLine = new SignActionSwitchLine();

    // Command
    private final AdminCommand adminCommand = new AdminCommand(this);
    private final TicketbgCommand ticketbgCommand = new TicketbgCommand(this);
    private final BaseCommand baseCommand = new BaseCommand();
    private final CardCommand cardCommand = new CardCommand(this);
    private final GeoCommand geoCommand = new GeoCommand(this);
    private final ConfigEditCommand configEditCommand = new ConfigEditCommand(this);
    private final WebLinkCommand webLinkCommand = new WebLinkCommand(this);

    // 将要移除
    private final CustomSignActionStation customSignActionStation = new CustomSignActionStation();
    private final SignActionShowroute signActionShowroute = new SignActionShowroute();
    private final RouteCommand routeCommand = new RouteCommand(this);


    @Override
    public void onEnable() {
        printLogo();
        plugin = this;
        // 生成配置文件
        copyResources();
        // 注册指令
        initCommands();
        // 注册监听器
        initListeners();
        // 加载经济系统
        setupEconomy();
        // 注册控制牌
        initSignActions();
        // 加载配置文件
        this.getComponentLogger().info(Component.text("开始异步读取配置文件...", NamedTextColor.DARK_AQUA));
        Bukkit.getScheduler().runTaskAsynchronously(this, sender -> {
            loadConfig(Bukkit.getConsoleSender());
            // 配置加载完成后回到主线程，补清上次关服时处于未加载区块的 bcspawn 列车（reload 不触发）
            Bukkit.getScheduler().runTask(this, () -> {
                if (MainConfig.cleanupBcspawnTrainsOnRestart) {
                    cleanupBcspawnTrainsOnStartup();
                }
            });
        });
    }

    /**
     * 加载所有配置
     * 加载插件和reload时调用
     *
     * @param sender sender
     */
    public void loadConfig(CommandSender sender) {
        try {
            // 将要移除
            RailwayRoutesConfig.load(this);

            MainConfig.loadMainConfig(this);
            // bossbar 实时进度定时任务（按新间隔重启；须在主线程调度）
            Bukkit.getScheduler().runTask(this, () -> BossbarManager.startTicker(this, MainConfig.bossbarUpdateIntervalTicks));
            RailwaySystemConfig.load(this);
            LineConfig.load(this);
            ItemsConfig.loadItemsConfig(this);
            StationIconConfig.load(this);
            StationAliasConfig.load(this);
            StationGroupConfig.load(this);
            MenuConfig.loadMenuConfig(this);
            MapConfig.loadMapConfig(this);
            plugin.getComponentLogger().info(Component.text("成功加载配置文件", NamedTextColor.GOLD));

            BCTicketDisplay.loadFont();

            // geojson 路由图
            GeoRouteEngine.load(this.geodataDir, this.getComponentLogger());
            plugin.getComponentLogger().info(Component.text("geojson路由图加载完成", NamedTextColor.GOLD));
            // 清空"最近车站"坐标缓存，使其按新图重新载入
            NearestLocItem.setPlatfromInfoList(new java.util.ArrayList<>());

            if (trainDatabaseManager != null) {
                trainDatabaseManager.close();
            }
            trainDatabaseManager = new TrainDatabaseManager(this);
            geoDatabaseManager = new GeoDatabaseManager(this);
            plugin.getComponentLogger().info(Component.text("数据库加载完成", NamedTextColor.GOLD));

            Menu.reloadAll();
            BCCardInfo.reloadAllCache();
        } catch (Exception e) {
            plugin.getComponentLogger().error(Component.text("加载配置时发生错误：" + e, NamedTextColor.RED));
            if (sender != null && !(sender instanceof ConsoleCommandSender)) {
                sender.sendMessage(Component.text("加载配置时发生错误：" + e, NamedTextColor.RED));
            }
            return;
        }

        plugin.getComponentLogger().info(Component.text("所有配置加载完成", NamedTextColor.GOLD));
        if (sender != null && !(sender instanceof ConsoleCommandSender)) {
            sender.sendMessage(Component.text("所有配置加载完成", NamedTextColor.GOLD));
        }

        // Web 后端对接：首次加载且启用时启动；已连接时（reload）补推 systems / lines 快照
        setupWebLink();
    }

    /**
     * 按配置启停 Web 后端对接：启用且尚未启动则启动；已连接（reload 场景）则补推系统 / 线路快照。
     * geojson 快照在 walkAll 成功后单独触发。
     */
    private void setupWebLink() {
        if (!MapConfig.isEnabled()) {
            // 运行中被改为 false 并 reload：彻底关闭已在跑的对接，停止后台重连
            if (webLink != null) {
                webLink.shutdown();
                webLink = null;
            }
            return;
        }
        if (webLink == null) {
            webLink = new WebLink(this);
            webLink.start();
        } else if (webLink.getClient().isConnected()) {
            // reload：线路 / 系统配置可能变更，补推
            webLink.getSnapshotPublisher().publishSystems();
            webLink.getSnapshotPublisher().publishLines();
            webLink.getSnapshotPublisher().publishStations();
        }
    }

    private void copyResources() {
        this.getComponentLogger().info(Component.text("拷贝配置文件...", NamedTextColor.DARK_AQUA));
        saveResourceIfAbsent(EnumConfig.MAIN_CONFIG.getFileName());
        saveResourceIfAbsent(EnumConfig.MESSAGES_CONFIG.getFileName());
        saveResourceIfAbsent(EnumConfig.MENU_MAIN.getFileName());
        saveResourceIfAbsent(EnumConfig.MENU_LOCATION.getFileName());
        saveResourceIfAbsent(EnumConfig.MENU_ITEMS.getFileName());
        saveResourceIfAbsent(EnumConfig.ICON_ITEMS.getFileName());
        saveResourceIfAbsent(EnumConfig.STATION_ALIAS.getFileName());
        saveResourceIfAbsent(EnumConfig.STATION_GROUP.getFileName());
        saveResourceIfAbsent(EnumConfig.MENU_TICKETBG.getFileName());
        saveResourceIfAbsent(EnumConfig.WEB_CONFIG.getFileName());
        saveResourceIfAbsent(EnumConfig.MENU_CARD.getFileName());
        saveResourceIfAbsent(EnumConfig.MENU_SYSTEM.getFileName());
        saveResourceIfAbsent(EnumConfig.RAILWAY_ROUTES_CONFIG.getFileName());
        saveResourceIfAbsent(EnumConfig.RAILWAY_SYSTEM_CONFIG.getFileName());
    }

    /**
     * 仅当目标文件尚不存在时，从 jar 内拷贝默认配置。
     *
     * @param fileName 相对于数据目录的资源文件名
     */
    private void saveResourceIfAbsent(String fileName) {
        if (!new File(getDataFolder(), fileName).exists()) {
            saveResource(fileName, /* replace */ false);
        }
    }

    private void initCommands() {
        LegacyPaperCommandManager<CommandSender> commandManager = LegacyPaperCommandManager.createNative(
                this,
                ExecutionCoordinator.simpleCoordinator()
        );
        @SuppressWarnings({"unchecked", "rawtypes"})
        AnnotationParser<C> annotationParser = new AnnotationParser(commandManager, CommandSender.class);
        annotationParser.parse(new CommandSuggestions(), new CommandParsers());
        annotationParser.parse(adminCommand, ticketbgCommand, baseCommand, geoCommand, cardCommand, configEditCommand, webLinkCommand);

        // 将要移除
        annotationParser.parse(new com.bigbrother.bilicraftticketsystem.deprecated.CommandSuggestions());
        annotationParser.parse(routeCommand);

        this.getComponentLogger().info(Component.text("指令注册成功", NamedTextColor.GOLD));
    }

    private void initListeners() {
        Bukkit.getPluginManager().registerEvents(new TrainListeners(), this);
        Bukkit.getPluginManager().registerEvents(new ExpressSkipListener(), this);
        Bukkit.getPluginManager().registerEvents(new PlayerListeners(), this);
        Bukkit.getPluginManager().registerEvents(new CardListeners(), this);
        Bukkit.getPluginManager().registerEvents(new TicketListeners(), this);
        Bukkit.getPluginManager().registerEvents(new WizardListeners(), this);
        Bukkit.getPluginManager().registerEvents(new GuardListeners(), this);
        Bukkit.getPluginManager().registerEvents(new BossbarManager(), this);

        // 安装了 Oraxen 时，注册 logo 资源包注入监听（把各系统 logo 作为带模型的物品图标分发）
        if (Bukkit.getPluginManager().getPlugin("Oraxen") != null) {
            Bukkit.getPluginManager().registerEvents(new OraxenLogoPack(), this);
            this.getComponentLogger().info(Component.text("成功Hook Oraxen 系统 logo 资源包注入", NamedTextColor.GOLD));
        }

        // 将要移除
        Bukkit.getPluginManager().registerEvents(signActionShowroute, this);

        this.getComponentLogger().info(Component.text("监听器注册成功", NamedTextColor.GOLD));
    }

    private void initSignActions() {
        SignAction.register(customSignActionAnnounce, true);
        SignAction.register(signActionBCSpawn);
        SignAction.register(customSignActionSpawn, true);
        SignAction.register(signActionPlatform, true);
        SignAction.register(signActionBcswitcher, true);
        SignAction.register(signActionSlowdown, true);
        SignAction.register(signActionIsExpress, true);
        SignAction.register(signActionSwitchLine, true);

        // 将要移除
        SignAction.register(customSignActionStation, true);
        SignAction.register(signActionShowroute);

        this.getComponentLogger().info(Component.text("控制牌注册成功", NamedTextColor.GOLD));

        // 注册列车导航属性（TC 自动随存档持久化，重启/重载后恢复）
        TrainCarts.plugin.getPropertyRegistry().register(BcRouteProperty.INSTANCE);
        TrainCarts.plugin.getPropertyRegistry().register(BcRouteIndexProperty.INSTANCE);
        TrainCarts.plugin.getPropertyRegistry().register(BcLastAdvanceNodeProperty.INSTANCE);
        TrainCarts.plugin.getPropertyRegistry().register(BcStartNodeProperty.INSTANCE);
        TrainCarts.plugin.getPropertyRegistry().register(BcLineIdProperty.INSTANCE);
        TrainCarts.plugin.getPropertyRegistry().register(BcTrainIdProperty.INSTANCE);
        this.getComponentLogger().info(Component.text("列车导航属性注册成功", NamedTextColor.GOLD));
    }

    /**
     * 加载经济插件
     */
    private void setupEconomy() {
        Plugin vaultPlugin = getServer().getPluginManager().getPlugin("Vault");
        if (vaultPlugin != null) {
            RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
            if (rsp != null) {
                econ = rsp.getProvider();
            }
            this.getComponentLogger().info(Component.text("Vault初始化成功", NamedTextColor.GOLD));
            return;
        }
        this.getComponentLogger().error(Component.text("Vault初始化失败！", NamedTextColor.RED));
        getServer().getPluginManager().disablePlugin(this);
    }

    private void printLogo() {
        List<Component> logo = List.of(
                Component.text("============================================================================================================\n"),
                Component.text("           ___    ___          _____    _            _             _      ___    _  _          _                   \n", NamedTextColor.GOLD),
                Component.text("    o O O | _ )  / __|        |_   _|  (_)    __    | |__   ___   | |_   / __|  | || |  ___   | |_    ___   _ __   \n", NamedTextColor.GOLD),
                Component.text("   o      | _ \\ | (__           | |    | |   / _|   | / /  / -_)  |  _|  \\__ \\   \\_, | (_-<   |  _|  / -_) | '  \\  \n", NamedTextColor.GOLD),
                Component.text("  TS__[O] |___/  \\___|         _|_|_  _|_|_  \\__|_  |_\\_\\  \\___|  _\\__|  |___/  _|__/  /__/_  _\\__|  \\___| |_|_|_| \n", NamedTextColor.GOLD),
                Component.text(" {======||\"\"\"\"\"||\"\"\"\"\"||\"\"\"\"\"||\"\"\"\"\"||\"\"\"\"\"||\"\"\"\"\"||\"\"\"\"\"||\"\"\"\"\"||\"\"\"\"\"||\"\"\"\"\"|| \"\"\"\"||\"\"\"\"\"||\"\"\"\"\"||\"\"\"\"\"||\"\"\"\"\"| \n", NamedTextColor.GOLD),
                Component.text("./o--000'`-0-0-'`-0-0-'`-0-0-'`-0-0-'`-0-0-'`-0-0-'`-0-0-'`-0-0-'`-0-0-'`-0-0-'`-0-0-'`-0-0-'`-0-0-'`-0-0-'`-0-0-' \n", NamedTextColor.GOLD),
                Component.text("=========================================== ")
                        .append(Component.text("v" + this.getPluginMeta().getVersion() + "  by " + String.join(", ", this.getPluginMeta().getAuthors()), NamedTextColor.AQUA))
                        .append(Component.text(" ==========================================="))
        );
        Component output = Component.text("\n");
        for (Component component : logo) {
            output = output.append(component);
        }
        this.getComponentLogger().info(output);
    }

    /**
     * 开服时销毁所有由 bcspawn 生成的列车（含已恢复加载的和仍未加载的）。
     * <p>
     * 关服时 TC 只把未加载列车存为 OfflineGroup（实体仍留在区块存档中），
     * 销毁它们需要异步加载区块，关服阶段无法完成，故放到开服时处理。
     */
    private void cleanupBcspawnTrainsOnStartup() {
        OfflineGroupManager offlineGroups = TrainCarts.plugin.getOfflineGroups();
        List<CompletableFuture<Boolean>> futures = new ArrayList<>();
        int destroyedLoaded = 0;
        for (TrainProperties prop : new ArrayList<>(TrainPropertiesStore.getAll())) {
            String bcTrainId = prop.get(BcTrainIdProperty.INSTANCE);
            if (bcTrainId == null || bcTrainId.isEmpty()) {
                // 不是 bcspawn 生成的列车，保留
                continue;
            }
            try {
                if (prop.hasHolder()) {
                    MinecartGroup group = prop.getHolder();
                    if (!group.isRemoved()) {
                        group.destroy();
                        destroyedLoaded++;
                    }
                } else if (offlineGroups.contains(prop.getTrainName())) {
                    // 异步强制加载列车所在区块并移除矿车实体，完成后 TC 自动清理离线记录与属性
                    futures.add(offlineGroups.destroyGroupAsync(prop.getTrainName()));
                }
            } catch (Exception e) {
                this.getComponentLogger().warn(Component.text("开服清理 bcspawn 列车 " + prop.getTrainName() + " 时出错：" + e, NamedTextColor.RED));
            }
        }

        final int loadedCount = destroyedLoaded;
        if (futures.isEmpty()) {
            this.getComponentLogger().info(Component.text("开服清理：已销毁 " + loadedCount + " 列 bcspawn 生成的列车", NamedTextColor.GOLD));
            return;
        }
        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).whenComplete((unused, err) -> {
            int offlineCount = 0;
            for (CompletableFuture<Boolean> future : futures) {
                if (!future.isCompletedExceptionally() && Boolean.TRUE.equals(future.getNow(Boolean.FALSE))) {
                    offlineCount++;
                }
            }
            this.getComponentLogger().info(Component.text("开服清理：已销毁 " + loadedCount + " 列已加载、"
                    + offlineCount + "/" + futures.size() + " 列未加载的 bcspawn 生成的列车", NamedTextColor.GOLD));
        });
    }

    /**
     * 关服时销毁所有已加载的由 bcspawn 生成的列车。
     * 未加载的列车无法在关服阶段销毁，由 {@link #cleanupBcspawnTrainsOnStartup()} 在下次开服时清理。
     */
    private void cleanupBcspawnTrains() {
        int destroyed = 0;
        for (MinecartGroup group : MinecartGroupStore.getGroups().cloneAsIterable()) {
            if (group == null || group.isEmpty() || group.isUnloaded() || group.isRemoved()) {
                continue;
            }
            if (BcTrainIdProperty.read(group).isEmpty()) {
                // 不是 bcspawn 生成的列车，保留
                continue;
            }
            try {
                group.destroy();
                destroyed++;
            } catch (Exception e) {
                this.getComponentLogger().warn(Component.text("销毁 bcspawn 列车时出错：" + e, NamedTextColor.RED));
            }
        }
        this.getComponentLogger().info(Component.text("已清理 " + destroyed + " 列 bcspawn 生成的列车", NamedTextColor.GOLD));
    }

    @Override
    public void onDisable() {
        // Plugin shutdown logic
        SignAction.unregister(customSignActionAnnounce);
        SignAction.unregister(signActionBCSpawn);
        SignAction.unregister(customSignActionSpawn);
        SignAction.unregister(signActionPlatform);
        SignAction.unregister(signActionBcswitcher);
        SignAction.unregister(signActionSlowdown);

        // 停止全部站台引导并清理残留全息实体
        PlatformGuide.stopAll();
        BossbarManager.stopTicker();

        // 按配置销毁已加载的 bcspawn 生成的列车（带 bcTrainId 属性），未加载的在下次开服时清理
        if (MainConfig.cleanupBcspawnTrainsOnRestart) {
            cleanupBcspawnTrains();
        }

        if (webLink != null) {
            webLink.shutdown();
        }

        BCCardInfo.saveAll();
        trainDatabaseManager.close();

        Bukkit.getScheduler().cancelTasks(plugin);
    }
}
