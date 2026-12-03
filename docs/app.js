(() => {
  const RELEASE_BASE = "https://github.com/TIS199/GameCraft/releases/download/v3.3.3";

  const COMPARE_DATA = {
    chess: {
      img2d: "assets/chess-2d-toasts.png",
      img3d: "assets/chess-3d-table.png",
      caption2d: "Chess (2D Dialog) — Crisp Staunton sprites, hover square tooltips & top-right GameCraft Toasts (zero client mod needed).",
      caption3d: "Chess (3D Tabletop) — Sculpted wooden 3×3 board, animated 3D pieces & active-turn BossBar."
    },
    uno: {
      img2d: "assets/uno-2d-hand.png",
      img3d: "assets/uno-3d-table.png",
      caption2d: "UNO (2D Dialog) — Playable green-bordered cards, draw/discard piles & one-click 3D toggle.",
      caption3d: "UNO (3D Tabletop) — Green felt tabletop with fanned 3D cards, deck & live active color ring."
    },
    sudoku: {
      img2d: "assets/sudoku-2d-board.png",
      img3d: "assets/sudoku-3d-table.png",
      caption2d: "Sudoku (2D Dialog) — Interactive 9×9 grid with shaded 3×3 boxes & turn notification Toast.",
      caption3d: "Sudoku (3D Tabletop) — Tactile raised ceramic digit tiles on a physical 3×3 table."
    },
    solitaire: {
      img2d: "assets/solitaire-2d-table.png",
      img3d: "assets/solitaire-3d-table.png",
      caption2d: "Solitaire (2D Dialog) — Klondike stock, waste, 4 Ace foundations & 7 cascade columns.",
      caption3d: "Solitaire (3D Tabletop) — Stacked face-down decks, green selection ring & live BossBar counter."
    }
  };

  const ECO_TABS = {
    paper: {
      title: "Paper / Folia Server Core (GameCraft.jar)",
      desc: "Flagship zero-NMS server plugin for Paper & Folia 1.21.11–26.3. Vanilla Java players play all 10 official games (including Roulette & Blackjack + opt-in 3rd-party modules) in 2D Dialogs with 64 custom pixel-art icons; Fabric/NeoForge clients unlock 3D tabletops; Bedrock players play via Geyser Forms.",
      bullets: [
        "<strong>Zero Chest GUIs:</strong> Built on native Paper Dialogs, Brigadier commands, 64 custom pixel-art UI icons, and Folia region schedulers.",
        "<strong>9 Pure-Reflection Hooks:</strong> PlaceholderAPI, LuckPerms 5.x (live ContextCalculator), ViaVersion (down to 1.8.x), Multiverse-Core v4/v5, WorldGuard, DiscordSRV, VentureChat, BetterChat & Geyser/Floodgate.",
        "<strong>Hardened Storage &amp; 3rd-Party Gate:</strong> SQLite WAL or MariaDB leaderboards, plus opt-in 3rd-party modules (<code>modules.third-party.enabled: false</code> by default).",
        "<strong>Resource Pack Ready:</strong> Auto-serves <code>gamecraft-resource-pack.zip</code> via <code>manifest.xml</code> so vanilla 2D boards, 64 custom icons, and 249 country flags render crisply."
      ],
      downloadUrl: "https://github.com/TIS199/GameCraft/releases/tag/v3.3.3",
      downloadLabel: "Download Paper Core (GitHub Releases)",
      codeTitle: "plugins/GameCraft/config.yml",
      code: `modules:
  enabled-games:
    - chess
    - checkers
    - ludo
    - chinese-checkers
    - monopoly
    - uno
    - solitaire
    - sudoku
    - blackjack
    - roulette
  third-party:
    enabled: false   # Opt-in! Run /gc thirdparty enable to allow modules/third-party/*.jar

ui:
  custom-emoji-textures: true

resource-pack:
  enabled: true
  source: manifest   # Auto-serves gamecraft-resource-pack.zip from GitHub Releases

# In-game shortcut to download all 10 official game JARs:
# /gc update module all`,
      callout: "Important for PaperMC: Vanilla Java players need gamecraft-resource-pack.zip for 2D boards, 64 custom emoji textures & country flags. It is prompted automatically via manifest.xml, or downloadable directly from GitHub Releases for custom hosting."
    },
    fabric: {
      title: "Fabric Universal Mod (Client+Server, Dedicated Server-Only, Singleplayer & LAN)",
      desc: "Zero-mixin universal JAR (environment: '*') for Minecraft 1.21.11, 26.1.2, 26.2, and 26.3. Works seamlessly across all 4 modes: 3D Client+Server, Dedicated Server-Only (vanilla guests play 2D), Singleplayer (even with cheats OFF), and Open to LAN.",
      bullets: [
        "<strong>Requires Fabric Loader (>=0.18.4) + Fabric API:</strong> Bundles <code>mod-common</code>, <code>gamecraft-api</code>, <code>snakeyaml</code>, 221 3D models, 64 custom icons &amp; 249 flags via Jar-in-Jar.",
        "<strong>3D Client Mode:</strong> Join any Paper, Fabric, or NeoForge GameCraft server — no game module JARs needed on the client.",
        "<strong>Dedicated Server, Singleplayer &amp; LAN:</strong> Drop any of the 10 game JARs into <code>config/gamecraft/modules/</code> (or run <code>/gc update module all</code>). Vanilla clients still play in 2D!",
        "<strong>Opt-In 3rd-Party Modules &amp; Modded Ecosystem:</strong> Supports <code>modules.third-party.enabled</code> (default <code>false</code>), per-dimension policies, LuckPerms &amp; ViaFabric hooks."
      ],
      downloadUrl: "https://github.com/TIS199/GameCraft/releases/tag/v3.3.3",
      downloadLabel: "Download Fabric Mod (GitHub Releases)",
      codeTitle: "Fabric Server / Singleplayer Setup",
      code: `# 1. Put Fabric API + matching JAR in mods/:
mods/gamecraft-fabric-1.21.11-3.3.3+1.21.11.jar

# 2. (Server / LAN / Singleplayer only) Drop game JARs into:
config/gamecraft/modules/
  ├── chess.jar
  ├── uno.jar
  ├── blackjack.jar
  ├── roulette.jar
  ├── ... (or run /gc update module all)
  └── third-party/   # Opt-in via /gc thirdparty enable

# 3. Enable in config/gamecraft/config.yml and run /gc play!`,
      callout: "Joining an existing GameCraft server as a 3D client? Just install Fabric API + this mod in .minecraft/mods/ — all 221 3D models, 64 custom icons, 2D boards, and 249 flags are already bundled inside!"
    },
    neoforge: {
      title: "NeoForge Universal Mod (Client+Server, Dedicated Server-Only, Singleplayer & LAN)",
      desc: "Self-contained, zero-mixin universal NeoForge mod with strictly isolated client entrypoint for Minecraft 1.21.11, 26.1.2, 26.2, and 26.3 — requiring zero external library or API mods across all 4 deployment modes.",
      bullets: [
        "<strong>Zero Extra Mod Dependencies:</strong> Only requires NeoForge matching your Minecraft version — all 221 models, 64 icons &amp; libraries are bundled via Jar-in-Jar (<code>GAMELIBRARY</code>).",
        "<strong>Safe .optional() Channels:</strong> Connects to Paper, Fabric, NeoForge, and completely vanilla servers without mismatched-channel kicks.",
        "<strong>Dedicated Server-Only, Singleplayer &amp; LAN:</strong> Boots cleanly on headless servers with zero client classloading; world owners get admin control even with cheats OFF.",
        "<strong>Opt-In 3rd-Party Modules &amp; Modded Dimensions:</strong> Full <code>/gc thirdparty</code> controls, custom dimension policies, LuckPerms/ViaVersion hooks, and zero telemetry."
      ],
      downloadUrl: "https://github.com/TIS199/GameCraft/releases/tag/v3.3.3",
      downloadLabel: "Download NeoForge Mod (GitHub Releases)",
      codeTitle: "NeoForge Server / Singleplayer Setup",
      code: `# 1. Put matching NeoForge JAR in mods/ (no extra API mod needed!):
mods/gamecraft-neoforge-1.21.11-3.3.3+1.21.11.jar

# 2. (Server / LAN / Singleplayer only) Drop game JARs into:
config/gamecraft/modules/
  ├── chess.jar
  ├── uno.jar
  ├── blackjack.jar
  ├── roulette.jar
  └── third-party/   # Opt-in via /gc thirdparty enable

# 3. Run /gc play in-game and toggle 2D/3D anytime via /gc mode`,
      callout: "Cross-loader compatible! A NeoForge client can join a Paper or Fabric GameCraft server with full 3D tabletops, and vanilla Java clients can join a NeoForge server in 2D Dialogs."
    },
    proxy: {
      title: "Velocity & BungeeCord Network Companion",
      desc: "Link multiple Paper/Folia lobbies across Velocity (3.4+ / 4.x) or BungeeCord / Waterfall (1.21+ – 26.x) with cross-server invitations, one-click auto-seating, debounced telemetry, and optional HMAC-SHA256 signing.",
      bullets: [
        "<strong>Cross-Server /gc invite:</strong> Invite players on any lobby across your network — clicking [Accept &amp; Switch] transfers and seats them automatically.",
        "<strong>Debounced Network Counters:</strong> Clean 2s-debounced sync &amp; 10s heartbeats power <code>/gcnetwork status</code> and PlaceholderAPI <code>%gamecraft_network_games%</code>.",
        "<strong>Client-Spoof Protection + Optional HMAC:</strong> Strictly blocks non-backend connections on <code>gamecraft:proxy</code> and supports shared-secret HMAC-SHA256 signing.",
        "<strong>Shared Leaderboards:</strong> Pair with MariaDB on your Paper backends for unified network-wide ELO &amp; flags."
      ],
      downloadUrl: "https://github.com/TIS199/GameCraft/releases/tag/v3.3.3",
      downloadLabel: "Download Proxy Companion (GitHub Releases)",
      codeTitle: "Proxy + Backend Paper Configuration",
      code: `# 1. Drop gc-velocity.jar (Velocity 3.4+/4.x)
#    OR gc-bungeecord.jar (BungeeCord/Waterfall 1.21+) into proxy plugins/

# 2. On each Paper backend (plugins/GameCraft/config.yml):
proxy:
  type: velocity        # or: bungeecord
  secret: ""            # optional shared HMAC secret (matches proxy secret.txt)

storage:
  type: mariadb         # optional shared network leaderboards`,
      callout: "Requires GameCraft PaperMC on each Paper/Folia backend server. Collects zero telemetry."
    },
    bedrock: {
      title: "Geyser & Floodgate Bedrock Cross-Play",
      desc: "First-class Bedrock Edition support via gc-geyser-addon.jar (Geyser 2.11.2+). Bedrock players compete directly at the same tables as 2D and 3D Java players — including Roulette, Blackjack, and 3rd-party modules.",
      bullets: [
        "<strong>One-File Setup:</strong> Drop <code>gc-geyser-addon.jar</code> into Geyser's <code>extensions/</code> folder (Spigot, Velocity, BungeeCord, or Standalone).",
        "<strong>Auto-Pack &amp; 221 Custom Icons:</strong> Automatically extracts <code>gamecraft-bedrock.mcpack</code> (v1.2.1) and registers all 221 Geyser v2 custom items (+ optional <code>third-party/</code> packs).",
        "<strong>Cumulus SimpleForm UI:</strong> Native touch/controller-friendly move menus with custom item icons + Hotbar Slot 3 quick reopen and clean emoji fallbacks.",
        "<strong>Zero Pack Conflicts:</strong> GameCraft automatically skips sending the Java .zip pack to Bedrock players."
      ],
      downloadUrl: "https://github.com/TIS199/GameCraft/releases/tag/v3.3.3",
      downloadLabel: "Download Geyser Addon (GitHub Releases)",
      codeTitle: "Geyser + Paper Bedrock Config",
      code: `# 1. Drop gc-geyser-addon.jar into Geyser's extensions/ folder
#    (Works on Geyser-Spigot, Geyser-Velocity, Geyser-BungeeCord, Standalone)

# 2. Verify in Paper plugins/GameCraft/config.yml:
bedrock:
  enabled: true
  auto-open-forms: true
  require-resource-pack: true`,
      callout: "Prefer manual Geyser folders instead of an extension? Download gamecraft-bedrock.mcpack (for packs/) and gamecraft-mappings.json (for custom_mappings/) from GitHub Releases."
    }
  };

  const COMMANDS_REF = [
    { code: "/gc play [game] [mode] [diff] [seats]", desc: "Open native Lobby Dialog or direct-launch a match (e.g. /gc play blackjack solo medium)", perm: "gamecraft.use" },
    { code: "/gc mode [2d|3d|auto]", desc: "Hot-swap between 2D Dialogs and 3D Tabletops anytime (even mid-match)", perm: "gamecraft.mode.switch" },
    { code: "/gc flag [country]", desc: "Open searchable 249-country flag picker or set your GameCraft-only country badge", perm: "gamecraft.flag.change" },
    { code: "/gc lb [game] [elo|wins|winrate|streak]", desc: "View database-backed per-game & overall Leaderboards (/gc top)", perm: "gamecraft.leaderboard" },
    { code: "/gc stats [player]", desc: "Inspect player flag, ELO rating, W-L-D record & win streaks", perm: "gamecraft.use" },
    { code: "/gc chat [match|global]", desc: "Toggle private multiplayer Match Chat vs. Global Chat (!msg sends once globally)", perm: "gamecraft.chat.toggle" },
    { code: "/gc invite <player>  •  /gc accept [host]", desc: "Invite local or cross-server players and auto-seat into waiting rooms", perm: "gamecraft.use" },
    { code: "/gc room  •  /gc start  •  /gc cancel", desc: "Manage your multiplayer waiting room before match start", perm: "gamecraft.use" },
    { code: "/gc timer [spec] [behavior]", desc: "Set room match clocks (unlimited, 5+3, 30s, 5m + eliminate/auto-move/skip-turn/draw-card)", perm: "gamecraft.use" },
    { code: "/gc forfeit  •  /gc sit  •  /gc stand", desc: "Forfeit current match (restores inventory) or sit on nearby GameCraft chairs", perm: "gamecraft.use / none" },
    { code: "/gc pack  •  /gc clientmod  •  /gc news", desc: "Re-send Java resource pack prompt, get 3D mod links, or view manifest news", perm: "none" },
    { code: "/gc status  •  /gc worlds", desc: "Inspect active mode, detected plugin hooks, custom icon status & world policies", perm: "none / gamecraft.use" },
    { code: "/gc modules [list|official|thirdparty|info <id>|reload]", desc: "List official & 3rd-party modules, inspect metadata, or hot-reload modules", perm: "none / gamecraft.admin" },
    { code: "/gc thirdparty [status|list|enable|disable|allow <id>|block <id>|unblock <id>|reload]", desc: "Manage opt-in 3rd-party game modules (disabled by default in config.yml)", perm: "gamecraft.admin" },
    { code: "/gc update [check|core|module <id|all>]", desc: "Check manifest.xml and download SHA-256 verified core or game module JARs", perm: "gamecraft.admin" },
    { code: "/gc furniture table|chair|give|remove", desc: "Place, give, or remove permanent protected 3×3 tables & auto-facing chairs", perm: "gamecraft.admin" },
    { code: "/gc enable <id>  •  /gc disable <id>  •  /gc reload  •  /gcnetwork", desc: "Toggle game modules, reload config/manifest, or run proxy /gcnetwork commands", perm: "gamecraft.admin / none" }
  ];

  const PAPI_REF = [
    { code: "%gamecraft_modules_loaded%", desc: "Number of loaded GameCraft game modules on this server", perm: "Server" },
    { code: "%gamecraft_active_games%  •  %gamecraft_network_games%", desc: "Local active matches / total proxy network-wide active matches", perm: "Server / Proxy" },
    { code: "%gamecraft_in_game%  •  %gamecraft_current_game%", desc: "Whether player is in a match (true/false) & active game ID", perm: "Session" },
    { code: "%gamecraft_mode%  •  %gamecraft_in_match_chat%", desc: "2D / 3D / Bedrock 3D / Legacy Chat & private Match Chat state", perm: "Session" },
    { code: "%gamecraft_bedrock_player%  •  %gamecraft_player_sitting%", desc: "Bedrock cross-play detection & chair sitting state", perm: "Client" },
    { code: "%gamecraft_client_version%  •  %gamecraft_client_protocol%", desc: "ViaVersion client release label (e.g. 1.21.11, 1.8.x) & protocol ID", perm: "ViaVersion" },
    { code: "%gamecraft_world_allowed%  •  %gamecraft_world_alias%", desc: "Whether current world permits matches & Multiverse-Core alias", perm: "Multiverse" },
    { code: "%gamecraft_luckperms_group%", desc: "Player's cached LuckPerms primary group (plus 4 live ContextCalculator keys)", perm: "LuckPerms" },
    { code: "%gamecraft_flag%  •  %gamecraft_flag_glyph%", desc: "ISO country code (e.g. BD) & custom font PUA flag glyph", perm: "Flags" },
    { code: "%gamecraft_flag_emoji%  •  %gamecraft_country%", desc: "Unicode flag emoji & English country name", perm: "Flags" },
    { code: "%gamecraft_elo%  •  %gamecraft_elo_<game>%", desc: "Overall or per-game PvP ELO rating (e.g. %gamecraft_elo_chess%)", perm: "Stats (Online/Offline)" },
    { code: "%gamecraft_wins%  •  %gamecraft_losses%  •  %gamecraft_draws%", desc: "Overall or per-game (_<game>) match win/loss/draw totals", perm: "Stats (Online/Offline)" },
    { code: "%gamecraft_winrate%  •  %gamecraft_streak%  •  %gamecraft_best_streak%", desc: "Overall or per-game (_<game>) winrate % and win streaks", perm: "Stats (Online/Offline)" },
    { code: "%gamecraft_top_<game>_<1..10>_<name|elo|wins|winrate|streak|flag>%", desc: "15s-cached top-10 leaderboard entries for holograms & scoreboards", perm: "Leaderboards" }
  ];

  // Toast helper
  const toastEl = document.getElementById("toast");
  let toastTimer;
  function showToast(msg) {
    toastEl.textContent = msg;
    toastEl.classList.add("show");
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => toastEl.classList.remove("show"), 2300);
  }

  async function copyText(text, label) {
    try {
      await navigator.clipboard.writeText(text);
      showToast(`Copied: ${label || text}`);
    } catch {
      const ta = document.createElement("textarea");
      ta.value = text;
      document.body.appendChild(ta);
      ta.select();
      document.execCommand("copy");
      ta.remove();
      showToast(`Copied: ${label || text}`);
    }
  }

  // Mobile nav toggle
  const navToggle = document.getElementById("navToggle");
  const navLinks = document.getElementById("navLinks");
  navToggle?.addEventListener("click", () => navLinks.classList.toggle("open"));
  navLinks?.querySelectorAll("a").forEach((a) => a.addEventListener("click", () => navLinks.classList.remove("open")));

  // 2D vs 3D Compare Slider
  const compareRange = document.getElementById("compareRange");
  const compareOverlay = document.getElementById("compareOverlay");
  const compareDivider = document.getElementById("compareDivider");
  const compareImg2d = document.getElementById("compareImg2d");
  const compareImg3d = document.getElementById("compareImg3d");
  const compareCap = document.getElementById("compareCaption");
  const compareStage = document.getElementById("compareStage");
  const compareSideGrid = document.getElementById("compareSideGrid");
  const sideImg2d = document.getElementById("sideImg2d");
  const sideImg3d = document.getElementById("sideImg3d");
  const sideCap2d = document.getElementById("sideCap2d");
  const sideCap3d = document.getElementById("sideCap3d");
  const toggleViewBtn = document.getElementById("toggleCompareView");
  let sideBySide = false;

  function setSliderPos(val) {
    const pct = Math.max(0, Math.min(100, Number(val)));
    compareOverlay.style.clipPath = `inset(0 ${100 - pct}% 0 0)`;
    compareDivider.style.left = `${pct}%`;
  }

  function loadCompareGame(key) {
    const d = COMPARE_DATA[key];
    if (!d) return;
    compareImg2d.src = d.img2d;
    compareImg3d.src = d.img3d;
    sideImg2d.src = d.img2d;
    sideImg3d.src = d.img3d;
    sideCap2d.textContent = d.caption2d;
    sideCap3d.textContent = d.caption3d;
    compareCap.innerHTML = `<span><strong>2D:</strong> ${d.caption2d.split("—")[1]}</span><span><strong>3D:</strong> ${d.caption3d.split("—")[1]}</span>`;
  }

  compareRange?.addEventListener("input", (e) => setSliderPos(e.target.value));
  document.querySelectorAll("[data-compare]").forEach((btn) => {
    btn.addEventListener("click", () => {
      document.querySelectorAll("[data-compare]").forEach((b) => b.classList.remove("active"));
      btn.classList.add("active");
      loadCompareGame(btn.dataset.compare);
    });
  });

  toggleViewBtn?.addEventListener("click", () => {
    sideBySide = !sideBySide;
    compareStage.style.display = sideBySide ? "none" : "block";
    compareSideGrid.classList.toggle("active", sideBySide);
    toggleViewBtn.textContent = sideBySide ? "Switch to Interactive Slider" : "Switch to Side-by-Side";
  });

  loadCompareGame("chess");
  setSliderPos(50);

  // Lightbox
  const lightbox = document.getElementById("lightbox");
  const lightboxImg = document.getElementById("lightboxImg");
  const lightboxCaption = document.getElementById("lightboxCaption");
  function openLightbox(src, caption) {
    lightboxImg.src = src;
    lightboxCaption.textContent = caption || "";
    lightbox.classList.add("open");
  }
  document.querySelectorAll("[data-lightbox]").forEach((el) => {
    el.addEventListener("click", () => {
      const img = el.querySelector("img");
      openLightbox(el.dataset.lightbox || img.src, el.dataset.caption || img.alt);
    });
  });
  document.getElementById("lightboxClose")?.addEventListener("click", () => lightbox.classList.remove("open"));
  lightbox?.addEventListener("click", (e) => {
    if (e.target === lightbox) lightbox.classList.remove("open");
  });
  document.addEventListener("keydown", (e) => {
    if (e.key === "Escape") lightbox.classList.remove("open");
  });

  // Game filters
  document.querySelectorAll("[data-filter]").forEach((btn) => {
    btn.addEventListener("click", () => {
      document.querySelectorAll("[data-filter]").forEach((b) => b.classList.remove("active"));
      btn.classList.add("active");
      const categories = btn.dataset.filter.split(" ");
      document.querySelectorAll(".game-card").forEach((card) => {
        const tags = (card.dataset.tags || "").split(" ");
        card.classList.toggle("hidden", !categories.includes("all") && !categories.some((category) => tags.includes(category)));
      });
    });
  });

  // Ecosystem Tabs
  const ecoTitle = document.getElementById("ecoTitle");
  const ecoDesc = document.getElementById("ecoDesc");
  const ecoBullets = document.getElementById("ecoBullets");
  const ecoDownloadBtn = document.getElementById("ecoDownloadBtn");
  const ecoCodeTitle = document.getElementById("ecoCodeTitle");
  const ecoCode = document.getElementById("ecoCode");
  const ecoCallout = document.getElementById("ecoCallout");
  let currentEcoCode = "";

  function loadEcoTab(key) {
    const t = ECO_TABS[key];
    if (!t) return;
    if (ecoTitle) ecoTitle.textContent = t.title;
    if (ecoDesc) ecoDesc.textContent = t.desc;
    if (ecoBullets) ecoBullets.innerHTML = t.bullets.map((b) => `<li><span>${b}</span></li>`).join("");
    if (ecoDownloadBtn) {
      ecoDownloadBtn.href = t.downloadUrl;
      ecoDownloadBtn.textContent = t.downloadLabel;
    }
    if (ecoCodeTitle) ecoCodeTitle.textContent = t.codeTitle;
    if (ecoCode) ecoCode.textContent = t.code;
    if (ecoCallout) ecoCallout.textContent = t.callout;
    currentEcoCode = t.code;
  }

  document.querySelectorAll("[data-eco]").forEach((btn) => {
    btn.addEventListener("click", () => {
      document.querySelectorAll("[data-eco]").forEach((b) => b.classList.remove("active"));
      btn.classList.add("active");
      loadEcoTab(btn.dataset.eco);
    });
  });
  document.getElementById("copyEcoCode")?.addEventListener("click", () => copyText(currentEcoCode, ecoCodeTitle.textContent));
  loadEcoTab("paper");

  // Command & Placeholder Explorer
  const refList = document.getElementById("refList");
  const refSearch = document.getElementById("refSearch");
  let activeRefMode = "commands";

  function renderRef() {
    const rawQuery = (refSearch.value || "").trim();
    const q = rawQuery.toLowerCase();
    const rows = (activeRefMode === "commands" ? COMMANDS_REF : PAPI_REF).filter(
      (r) => !q || r.code.toLowerCase().includes(q) || r.desc.toLowerCase().includes(q) || r.perm.toLowerCase().includes(q)
    );
    refList.replaceChildren();
    if (!rows.length) {
      const emptyItem = document.createElement("div");
      emptyItem.className = "ref-item";
      const emptyDesc = document.createElement("div");
      emptyDesc.className = "ref-desc";
      emptyDesc.textContent = `No matches for "${rawQuery}". Try "flag", "elo", "mode", "thirdparty", or "furniture".`;
      emptyItem.appendChild(emptyDesc);
      refList.appendChild(emptyItem);
      return;
    }
    const frag = document.createDocumentFragment();
    rows.forEach((r) => {
      const item = document.createElement("div");
      item.className = "ref-item";
      item.title = "Click to copy";
      const codeEl = document.createElement("div");
      codeEl.className = "ref-code";
      codeEl.textContent = r.code;
      const descEl = document.createElement("div");
      descEl.className = "ref-desc";
      descEl.textContent = r.desc;
      const permEl = document.createElement("div");
      permEl.className = "ref-perm";
      permEl.textContent = (activeRefMode === "commands" ? "Permission: " : "Category: ") + r.perm;
      item.append(codeEl, descEl, permEl);
      item.addEventListener("click", () => {
        const primary = r.code.split("  •  ")[0];
        copyText(primary, primary);
      });
      frag.appendChild(item);
    });
    refList.appendChild(frag);
  }

  document.querySelectorAll("[data-ref]").forEach((btn) => {
    btn.addEventListener("click", () => {
      document.querySelectorAll("[data-ref]").forEach((b) => b.classList.remove("active"));
      btn.classList.add("active");
      activeRefMode = btn.dataset.ref;
      renderRef();
    });
  });
  refSearch?.addEventListener("input", renderRef);
  renderRef();

  // Copy buttons across page
  document.querySelectorAll("[data-copy]").forEach((btn) => {
    btn.addEventListener("click", () => copyText(btn.dataset.copy, btn.dataset.copy));
  });

  // Populate Mod version selector downloads cleanly
  const modVerSelect = document.getElementById("mcVerSelect");
  const fabricDlLink = document.getElementById("fabricDlLink");
  const neoforgeDlLink = document.getElementById("neoforgeDlLink");
  const javaNote = document.getElementById("javaVerNote");

  function updateModDownloads() {
    const mc = modVerSelect.value;
    fabricDlLink.href = `${RELEASE_BASE}/gamecraft-fabric-${mc}-3.3.3%2B${mc}.jar`;
    fabricDlLink.textContent = `Fabric ${mc} (.jar)`;
    neoforgeDlLink.href = `${RELEASE_BASE}/gamecraft-neoforge-${mc}-3.3.3%2B${mc}.jar`;
    neoforgeDlLink.textContent = `NeoForge ${mc} (.jar)`;
    javaNote.textContent = mc === "1.21.11" ? "Requires Java 21+" : "Requires Java 25";
  }

  modVerSelect?.addEventListener("change", updateModDownloads);
  if (modVerSelect) updateModDownloads();
})();
