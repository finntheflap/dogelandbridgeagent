package vn.dogeland.bridgeagent;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.File;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

public class BridgeAgent
extends JavaPlugin {
    private final Gson gson = new Gson();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5L)).build();
    private String webUrl;
    private String token;
    private String serverName;
    private int pollSeconds;
    private volatile long lastId = 0L;
    private File cursorFile;
    private volatile boolean cursorInit = false;

    public void onEnable() {
        this.saveDefaultConfig();
        this.cursorFile = new File(this.getDataFolder(), "command-cursor.txt");
        this.webUrl = this.getConfig().getString("web-url", "http://44.222.244.164/api/v1").trim();
        this.token = this.getConfig().getString("token", "CHANGE_ME").trim();
        this.serverName = this.getConfig().getString("server-name", "").trim();
        this.pollSeconds = Math.max(1, this.getConfig().getInt("poll-seconds", 3));
        if (this.token.isEmpty() || this.token.equals("CHANGE_ME")) {
            this.getLogger().warning("Chưa cấu hình token trong config.yml — agent TẠM DỪNG.");
            return;
        }
        if (this.serverName.isEmpty()) {
            this.getLogger().warning("Chưa cấu hình server-name — CHỈ nhận lệnh moderation (mọi server), KHÔNG nhận lệnh shop theo server. Điền server-name khớp tên trong velocity.toml.");
        }
        Bukkit.getScheduler().runTaskTimerAsynchronously((Plugin)this, this::poll, 60L, (long)this.pollSeconds * 20L);
        this.getLogger().info("DogelandBridgeAgent đã bật. Web = " + this.webUrl + " | server = " + (this.serverName.isEmpty() ? "(chưa đặt)" : this.serverName) + " | poll mỗi " + this.pollSeconds + "s");
    }

    private void poll() {
        if (!this.cursorInit) {
            this.initCursor();
            this.cursorInit = true;
        }
        try {
            long newId;
            HttpRequest req;
            HttpResponse<String> res;
            String url = this.webUrl + "/bridge/commands?after=" + this.lastId;
            if (!this.serverName.isEmpty()) {
                url = url + "&server=" + URLEncoder.encode(this.serverName, StandardCharsets.UTF_8);
            }
            if ((res = this.http.send(req = HttpRequest.newBuilder().uri(URI.create(url)).header("x-bridge-token", this.token).timeout(Duration.ofSeconds(8L)).GET().build(), HttpResponse.BodyHandlers.ofString())).statusCode() != 200) {
                return;
            }
            JsonObject obj = (JsonObject)this.gson.fromJson(res.body(), JsonObject.class);
            if (obj == null) {
                return;
            }
            if (obj.has("commands")) {
                for (JsonElement el : obj.getAsJsonArray("commands")) {
                    String cmd;
                    JsonObject c = el.getAsJsonObject();
                    if (!c.has("command") || (cmd = c.get("command").getAsString()).isBlank()) continue;
                    if (cmd.startsWith("mmodescribe ")) {
                        Bukkit.getScheduler().runTask((Plugin)this, () -> this.describeItem(cmd));
                        continue;
                    }
                    Bukkit.getScheduler().runTask((Plugin)this, () -> {
                        this.getLogger().info("[Bridge] Chạy lệnh: " + cmd);
                        Bukkit.dispatchCommand((CommandSender)Bukkit.getConsoleSender(), (String)cmd);
                    });
                }
            }
            if (obj.has("lastId") && (newId = obj.get("lastId").getAsLong()) != this.lastId) {
                this.lastId = newId;
                this.saveCursor();
            }
        }
        catch (Exception e) {
            this.getLogger().warning("[Bridge] Poll lỗi: " + e.getMessage());
        }
    }

    private void initCursor() {
        Long saved = this.readCursorFile();
        if (saved != null) {
            this.lastId = saved;
            this.getLogger().info("[Bridge] Con trỏ lệnh nạp từ đĩa: " + this.lastId);
            return;
        }
        this.lastId = this.fetchServerCommandCursor();
        this.saveCursor();
        this.getLogger().info("[Bridge] Con trỏ lệnh khởi tạo = max server (" + this.lastId + ") — bỏ qua lệnh cũ.");
    }

    private Long readCursorFile() {
        try {
            String s;
            if (this.cursorFile != null && this.cursorFile.isFile() && !(s = new String(Files.readAllBytes(this.cursorFile.toPath()), StandardCharsets.UTF_8).trim()).isEmpty()) {
                return Long.parseLong(s);
            }
        }
        catch (Exception e) {
            this.getLogger().warning("[Bridge] Đọc con trỏ lỗi: " + e.getMessage());
        }
        return null;
    }

    private void saveCursor() {
        try {
            if (this.cursorFile != null) {
                if (this.cursorFile.getParentFile() != null) {
                    this.cursorFile.getParentFile().mkdirs();
                }
                Files.write(this.cursorFile.toPath(), Long.toString(this.lastId).getBytes(StandardCharsets.UTF_8), new OpenOption[0]);
            }
        }
        catch (Exception e) {
            this.getLogger().warning("[Bridge] Lưu con trỏ lỗi: " + e.getMessage());
        }
    }

    private long fetchServerCommandCursor() {
        try {
            JsonObject o;
            HttpRequest req = HttpRequest.newBuilder().uri(URI.create(this.webUrl + "/bridge/cursor")).header("x-bridge-token", this.token).timeout(Duration.ofSeconds(8L)).GET().build();
            HttpResponse<String> res = this.http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() == 200 && (o = (JsonObject)this.gson.fromJson(res.body(), JsonObject.class)) != null && o.has("commands") && !o.get("commands").isJsonNull()) {
                return o.get("commands").getAsLong();
            }
        }
        catch (Exception e) {
            this.getLogger().warning("[Bridge] Lấy con trỏ server lỗi: " + e.getMessage());
        }
        return 0L;
    }

    private void describeItem(String cmd) {
        String[] toks = cmd.trim().split("\\s+");
        if (toks.length < 4) {
            return;
        }
        String shopItemId = toks[1];
        String type = toks[2];
        String id = toks[3];
        String name = null;
        String material = null;
        ArrayList<String> lore = new ArrayList<String>();
        boolean ok = false;
        try {
            ItemStack is = this.buildMmoItem(type, id);
            if (is != null) {
                ItemMeta meta;
                material = is.getType().name();
                if (is.hasItemMeta() && (meta = is.getItemMeta()) != null) {
                    if (meta.hasDisplayName()) {
                        name = meta.getDisplayName();
                    }
                    if (meta.hasLore() && meta.getLore() != null) {
                        for (String l : meta.getLore()) {
                            lore.add(l == null ? "" : l);
                        }
                    }
                }
                ok = true;
            } else {
                this.getLogger().warning("[Bridge] MMOItems không tìm thấy: " + type + " " + id);
            }
        }
        catch (Throwable t) {
            this.getLogger().warning("[Bridge] Đọc MMOItems lỗi (" + type + " " + id + "): " + t.getMessage());
        }
        String fName = name;
        String fMaterial = material;
        ArrayList<String> fLore = lore;
        boolean fOk = ok;
        Bukkit.getScheduler().runTaskAsynchronously((Plugin)this, () -> this.postItemData(shopItemId, fOk, fName, fMaterial, fLore));
    }

    private ItemStack buildMmoItem(String type, String id) throws Exception {
        Class<?> typeClass = Class.forName("net.Indyuce.mmoitems.api.Type");
        Object typeObj = typeClass.getMethod("get", String.class).invoke(null, type.toUpperCase());
        if (typeObj == null) {
            return null;
        }
        Class<?> mmoClass = Class.forName("net.Indyuce.mmoitems.MMOItems");
        Object pluginObj = mmoClass.getField("plugin").get(null);
        Object stack = pluginObj.getClass().getMethod("getItem", typeClass, String.class).invoke(pluginObj, typeObj, id.toUpperCase());
        if (stack == null) {
            stack = pluginObj.getClass().getMethod("getItem", typeClass, String.class).invoke(pluginObj, typeObj, id);
        }
        return stack instanceof ItemStack ? (ItemStack)stack : null;
    }

    private void postItemData(String shopItemId, boolean ok, String name, String material, List<String> lore) {
        try {
            JsonObject body = new JsonObject();
            body.addProperty("shopItemId", shopItemId);
            body.addProperty("ok", Boolean.valueOf(ok));
            if (name != null) {
                body.addProperty("name", name);
            }
            if (material != null) {
                body.addProperty("material", material);
            }
            JsonArray arr = new JsonArray();
            for (String l : lore) {
                arr.add(l);
            }
            body.add("lore", (JsonElement)arr);
            HttpRequest req = HttpRequest.newBuilder().uri(URI.create(this.webUrl + "/shop/item-data")).header("x-bridge-token", this.token).header("Content-Type", "application/json").timeout(Duration.ofSeconds(8L)).POST(HttpRequest.BodyPublishers.ofString(this.gson.toJson((JsonElement)body), StandardCharsets.UTF_8)).build();
            this.http.send(req, HttpResponse.BodyHandlers.ofString());
            this.getLogger().info("[Bridge] Đã gửi chỉ số item #" + shopItemId + " (ok=" + ok + ", " + lore.size() + " dòng lore)");
        }
        catch (Exception e) {
            this.getLogger().warning("[Bridge] Gửi item-data lỗi: " + e.getMessage());
        }
    }
}
