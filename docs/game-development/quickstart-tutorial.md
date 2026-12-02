# Step-by-Step Quickstart Tutorial: Build a Complete 3rd-Party Module

In this tutorial, you will build a complete, production-ready 3rd-party GameCraft module from an empty folder — **Connect Four (`connect-four`)** — supporting:

- **Solo vs Computer** (`easy`, `medium`, `hard`, `expert` AI) with **paced, non-blocking bot thinking**
- **2-Player PvP** (local & cross-server rooms)
- **Match Timers** (respecting `/gc timer` & Setup Dialog presets: `PER_MOVE`, `PLAYER_CLOCK`, `MATCH_LIMIT`)
- **Draw Offers** (`supportsDrawOffer() -> true`)
- **Custom YAML Config** (`gamecraft-defaults.yml` auto-extracted to `games/connect-four.yml`)
- **Full Cross-Platform UI**: Vanilla 2D Dialogs, Modded 3D Tabletops (7 clickable column pads), Bedrock Cumulus Forms, Legacy Chat, Hotbar quick-actions, BossBar progress, TabList roster, top-right Toasts, ActionBar, sound effects, and GameCraft's custom 16×16 pixel-art emoji icons
- **Automated JUnit 5 Unit Tests** that run in milliseconds without starting Minecraft

Every line of code below targets `gamecraft-api` (`v1`, GameCraft `3.3.2`) and Java 21 bytecode (`--release 21`).

---

## Step 1: Prerequisites & Getting `gamecraft-api`

1. Install **JDK 21** or **JDK 25** (Adoptium Temurin recommended).
2. Obtain **`gamecraft-api-3.3.2.jar`** using either method:
   - **Option A (Fastest — GitHub Releases):** Download `gamecraft-api-3.3.2.jar` directly from [GameCraft GitHub Releases](https://github.com/TIS199/GameCraft/releases) and place it in your project's `libs/` folder.
   - **Option B (From Source):** Clone the GameCraft repository and run:
     ```bash
     ./gradlew :gamecraft-api:jar
     ```
     Copy `gamecraft-api/build/libs/gamecraft-api-3.3.2.jar` into your project's `libs/` folder.

> **Important:** `gamecraft-api-3.3.2.jar` is a **compile-time (`compileOnly` / `provided`)** dependency. **Never** copy it into a server's `plugins/` or `mods/` folder, and **never** shade/package it into your module JAR! GameCraft's core already provides `gamecraft-api` on the parent classloader.

---

## Step 2: Project Directory Structure

Create a new directory `gc-connect-four/` with this exact layout:

```text
gc-connect-four/
├── build.gradle.kts                                         (or build.gradle / pom.xml)
├── settings.gradle.kts
├── libs/
│   └── gamecraft-api-3.3.2.jar
└── src/
    ├── main/
    │   ├── java/
    │   │   └── com/example/connectfour/
    │   │       ├── ConnectFourBoard.java                    (Pure game rules + AI)
    │   │       └── ConnectFourModule.java                   (GameModule SPI entry point)
    │   └── resources/
    │       ├── gamecraft-defaults.yml                       (Auto-copied to games/connect-four.yml)
    │       └── META-INF/
    │           └── services/
    │               └── io.github.tis199.gamecraft.api.GameModule   (ServiceLoader registration!)
    └── test/
        └── java/
            └── com/example/connectfour/
                └── ConnectFourModuleTest.java               (JUnit 5 tests + fake harness)
```

---

## Step 3: Build Configuration (Gradle Kotlin, Gradle Groovy, or Maven)

Pick the build tool you prefer:

### Option A: Gradle — Kotlin DSL (`settings.gradle.kts` & `build.gradle.kts`)

**`settings.gradle.kts`**:
```kotlin
rootProject.name = "gc-connect-four"
```

**`build.gradle.kts`**:
```kotlin
plugins {
    `java-library`
    // Optional: uncomment only if your module bundles external third-party libraries (e.g. Gson, Guava)
    // id("com.gradleup.shadow") version "9.3.1"
}

group = "com.example"
version = "1.0.0"

repositories {
    mavenCentral()
}

java {
    // Compile with JDK 21+ and emit Java 21 bytecode so your JAR works on BOTH MC 1.21.11 (Java 21) and MC 26.x (Java 25)
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(21)
}

dependencies {
    // 1. GameCraft SPI — ALWAYS compileOnly (never implementation!)
    compileOnly(files("libs/gamecraft-api-3.3.2.jar"))

    // 2. Unit tests need gamecraft-api on the test classpath
    testImplementation(files("libs/gamecraft-api-3.3.2.jar"))
    testImplementation(platform("org.junit:junit-bom:5.12.2"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}

tasks.jar {
    // Tip: name your final JAR after your module ID (e.g. connect-four.jar)
    archiveFileName.set("connect-four.jar")
    manifest {
        attributes(
            "Implementation-Title" to "Connect Four for GameCraft",
            "Implementation-Version" to project.version
        )
    }
}
```

### Option B: Gradle — Groovy DSL (`build.gradle`)

```groovy
plugins {
    id 'java-library'
}

group = 'com.example'
version = '1.0.0'

repositories {
    mavenCentral()
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

tasks.withType(JavaCompile).configureEach {
    options.encoding = 'UTF-8'
    options.release = 21
}

dependencies {
    compileOnly files('libs/gamecraft-api-3.3.2.jar')

    testImplementation files('libs/gamecraft-api-3.3.2.jar')
    testImplementation platform('org.junit:junit-bom:5.12.2')
    testImplementation 'org.junit.jupiter:junit-jupiter'
    testRuntimeOnly 'org.junit.platform:junit-platform-launcher'
}

test {
    useJUnitPlatform()
}

jar {
    archiveFileName = 'connect-four.jar'
}
```

### Option C: Apache Maven (`pom.xml`)

```xml
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <groupId>com.example</groupId>
    <artifactId>connect-four</artifactId>
    <version>1.0.0</version>

    <properties>
        <maven.compiler.release>21</maven.compiler.release>
        <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
    </properties>

    <dependencies>
        <dependency>
            <groupId>io.github.tis199.gamecraft</groupId>
            <artifactId>gamecraft-api</artifactId>
            <version>3.3.2</version>
            <scope>system</scope>
            <systemPath>${project.basedir}/libs/gamecraft-api-3.3.2.jar</systemPath>
        </dependency>
        <dependency>
            <groupId>org.junit.jupiter</groupId>
            <artifactId>junit-jupiter</artifactId>
            <version>5.12.2</version>
            <scope>test</scope>
        </dependency>
    </dependencies>

    <build>
        <finalName>connect-four</finalName>
        <plugins>
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-compiler-plugin</artifactId>
                <version>3.13.0</version>
            </plugin>
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-surefire-plugin</artifactId>
                <version>3.5.2</version>
            </plugin>
        </plugins>
    </build>
</project>
```

### Bundling Private Third-Party Libraries (If Your Game Needs Any)

If your game uses an external library (such as a puzzle solver, board-game rules library, or Gson), **shade and relocate** it inside your JAR — while **strictly excluding** `gamecraft-api` and JAR signatures:

```kotlin
// Inside build.gradle.kts when using com.gradleup.shadow:
tasks.shadowJar {
    archiveFileName.set("connect-four.jar")
    archiveClassifier.set("")
    // Relocate private dependencies so they never clash with Paper/Fabric/other modules
    relocate("com.google.gson", "com.example.connectfour.libs.gson")
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA")
    // NEVER bundle gamecraft-api (compileOnly already excludes it, but double-check!)
    exclude("io/github/tis199/gamecraft/api/**")
}
```

---

## Step 4: Register Your Module for `ServiceLoader` & Default YAML Config

### 4.1 `src/main/resources/META-INF/services/io.github.tis199.gamecraft.api.GameModule`

Create this exact text file containing **only** the fully qualified class name of your `GameModule` implementation (with a public no-arg constructor):

```text
com.example.connectfour.ConnectFourModule
```

> **Watch Out:** Double-check the filename spelling (`io.github.tis199.gamecraft.api.GameModule`), make sure there is no `.txt` extension, and ensure the file has no UTF-8 BOM! If this file is missing or misspelled, GameCraft logs `JAR contains no GameModule ServiceLoader provider`.

### 4.2 `src/main/resources/gamecraft-defaults.yml`

GameCraft automatically copies `gamecraft-defaults.yml` from your JAR into `plugins/GameCraft/games/connect-four.yml` (Paper) or `config/gamecraft/games/connect-four.yml` (Fabric/NeoForge) on first load if the file does not exist yet:

```yaml
# Connect Four Module Configuration (auto-generated on first load)
# Delay in milliseconds before the computer drops a disc so players can follow along.
bot-delay-ms: 1100

# Allow human players in 2-player PvP matches to offer/accept a draw via Hotbar Slot 2.
allow-draw-offer: true

# Board dimensions (standard Connect Four is 6 rows x 7 columns).
rows: 6
cols: 7
```

---

## Step 5: Write the Pure Game Logic & AI (`ConnectFourBoard.java`)

Keep your game rules completely decoupled from `GameSession` and Minecraft! That makes your logic clean, deterministic, thread-safe, and effortless to unit-test.

Create `src/main/java/com/example/connectfour/ConnectFourBoard.java`:

```java
package com.example.connectfour;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Pure, self-contained Connect Four rules engine and difficulty-scaled AI.
 * Seat 0 = Red (1), Seat 1 = Yellow (2), Empty = 0.
 */
public final class ConnectFourBoard {
    public static final int EMPTY = 0;
    public static final int RED = 1;
    public static final int YELLOW = 2;

    private final int rows;
    private final int cols;
    private final int[][] grid; // grid[0] = top row, grid[rows - 1] = bottom row
    private int currentSeat = 0; // 0 = Red, 1 = Yellow
    private int moveCount = 0;
    private int lastRow = -1;
    private int lastCol = -1;
    private int winnerSeat = -1; // -1 = none yet, 0 = Red, 1 = Yellow
    private boolean draw = false;

    public ConnectFourBoard(int rows, int cols) {
        this.rows = Math.max(4, Math.min(8, rows));
        this.cols = Math.max(4, Math.min(9, cols));
        this.grid = new int[this.rows][this.cols];
    }

    private ConnectFourBoard(ConnectFourBoard other) {
        this.rows = other.rows;
        this.cols = other.cols;
        this.grid = new int[rows][cols];
        for (int r = 0; r < rows; r++) {
            System.arraycopy(other.grid[r], 0, this.grid[r], 0, cols);
        }
        this.currentSeat = other.currentSeat;
        this.moveCount = other.moveCount;
        this.lastRow = other.lastRow;
        this.lastCol = other.lastCol;
        this.winnerSeat = other.winnerSeat;
        this.draw = other.draw;
    }

    public ConnectFourBoard copy() { return new ConnectFourBoard(this); }
    public int rows() { return rows; }
    public int cols() { return cols; }
    public int currentSeat() { return currentSeat; }
    public int moveCount() { return moveCount; }
    public int lastRow() { return lastRow; }
    public int lastCol() { return lastCol; }
    public int winnerSeat() { return winnerSeat; }
    public boolean isDraw() { return draw; }
    public boolean isGameOver() { return winnerSeat >= 0 || draw; }
    public int cell(int r, int c) { return grid[r][c]; }

    public boolean canDrop(int col) {
        return !isGameOver() && col >= 0 && col < cols && grid[0][col] == EMPTY;
    }

    public List<Integer> legalColumns() {
        List<Integer> legal = new ArrayList<>(cols);
        for (int c = 0; c < cols; c++) {
            if (canDrop(c)) legal.add(c);
        }
        return legal;
    }

    /**
     * Drops a disc for the current seat into {@code col}.
     * Returns the landing row index, or -1 if the move is illegal.
     */
    public int drop(int col) {
        if (!canDrop(col)) return -1;
        int landingRow = -1;
        for (int r = rows - 1; r >= 0; r--) {
            if (grid[r][col] == EMPTY) {
                landingRow = r;
                break;
            }
        }
        if (landingRow < 0) return -1;

        int piece = currentSeat == 0 ? RED : YELLOW;
        grid[landingRow][col] = piece;
        lastRow = landingRow;
        lastCol = col;
        moveCount++;

        if (hasFourInARow(landingRow, col, piece)) {
            winnerSeat = currentSeat;
        } else if (moveCount >= rows * cols) {
            draw = true;
        } else {
            currentSeat = 1 - currentSeat;
        }
        return landingRow;
    }

    /** Renders a crisp ASCII/symbol grid that looks great in 2D Dialogs, Bedrock Forms, and Legacy Chat. */
    public List<String> renderLines() {
        List<String> lines = new ArrayList<>(rows + 1);
        for (int r = 0; r < rows; r++) {
            StringBuilder sb = new StringBuilder("| ");
            for (int c = 0; c < cols; c++) {
                int v = grid[r][c];
                boolean isLast = (r == lastRow && c == lastCol);
                if (v == RED) sb.append(isLast ? "[R]" : " R ");
                else if (v == YELLOW) sb.append(isLast ? "[Y]" : " Y ");
                else sb.append(" . ");
            }
            sb.append(" |");
            lines.add(sb.toString());
        }
        StringBuilder footer = new StringBuilder("  ");
        for (int c = 0; c < cols; c++) {
            footer.append(' ').append(c + 1).append(' ');
        }
        lines.add(footer.toString());
        return lines;
    }

    /** Chooses a column for the current seat based on difficulty ("easy", "medium", "hard", "expert"). */
    public int chooseBotColumn(String difficulty) {
        List<Integer> legal = legalColumns();
        if (legal.isEmpty()) return -1;
        String level = difficulty == null ? "medium" : difficulty.toLowerCase(Locale.ROOT);

        // Easy: mostly random, occasionally takes an immediate win
        if (level.equals("easy")) {
            if (ThreadLocalRandom.current().nextDouble() < 0.35) {
                int win = findImmediateWin(currentSeat);
                if (win >= 0) return win;
            }
            return legal.get(ThreadLocalRandom.current().nextInt(legal.size()));
        }

        // Always take an immediate win or block an immediate opponent win on medium+
        int immediateWin = findImmediateWin(currentSeat);
        if (immediateWin >= 0) return immediateWin;

        int opponentBlock = findImmediateWin(1 - currentSeat);
        if (opponentBlock >= 0 && (!level.equals("medium") || ThreadLocalRandom.current().nextDouble() < 0.80)) {
            return opponentBlock;
        }

        int depth = switch (level) {
            case "expert" -> 5;
            case "hard" -> 4;
            default -> 2;
        };

        int bestCol = legal.get(0);
        int bestScore = Integer.MIN_VALUE;
        int center = cols / 2;

        // Order columns center-first for stronger alpha-beta pruning
        legal.sort((a, b) -> Integer.compare(Math.abs(a - center), Math.abs(b - center)));

        for (int col : legal) {
            ConnectFourBoard next = this.copy();
            next.drop(col);
            int score = -negamax(next, depth - 1, -1_000_000, 1_000_000);
            if (level.equals("medium")) {
                score += ThreadLocalRandom.current().nextInt(-15, 16);
            }
            if (score > bestScore) {
                bestScore = score;
                bestCol = col;
            }
        }
        return bestCol;
    }

    private int findImmediateWin(int seat) {
        int piece = seat == 0 ? RED : YELLOW;
        for (int col : legalColumns()) {
            ConnectFourBoard probe = this.copy();
            probe.currentSeat = seat;
            int r = probe.drop(col);
            if (r >= 0 && probe.hasFourInARow(r, col, piece)) {
                return col;
            }
        }
        return -1;
    }

    private int negamax(ConnectFourBoard state, int depth, int alpha, int beta) {
        if (state.winnerSeat >= 0) {
            // The player who just moved won, so the side to move has lost
            return -100_000 - depth * 100;
        }
        if (state.draw) return 0;
        if (depth <= 0) return evaluate(state, state.currentSeat);

        int best = Integer.MIN_VALUE;
        int center = state.cols / 2;
        List<Integer> legal = state.legalColumns();
        legal.sort((a, b) -> Integer.compare(Math.abs(a - center), Math.abs(b - center)));

        for (int col : legal) {
            ConnectFourBoard next = state.copy();
            next.drop(col);
            int score = -negamax(next, depth - 1, -beta, -alpha);
            if (score > best) best = score;
            if (score > alpha) alpha = score;
            if (alpha >= beta) break;
        }
        return best;
    }

    private static int evaluate(ConnectFourBoard state, int seat) {
        int myPiece = seat == 0 ? RED : YELLOW;
        int oppPiece = seat == 0 ? YELLOW : RED;
        int score = 0;

        // Center column control bonus
        int center = state.cols / 2;
        for (int r = 0; r < state.rows; r++) {
            if (state.grid[r][center] == myPiece) score += 6;
            else if (state.grid[r][center] == oppPiece) score -= 6;
        }

        // Score all 4-cell windows
        int[][] dirs = {
            {0, 1}, {1, 0}, {1, 1}, {1, -1}
        };
        for (int r = 0; r < state.rows; r++) {
            for (int c = 0; c < state.cols; c++) {
                for (int[] d : dirs) {
                    int endR = r + 3 * d[0];
                    int endC = c + 3 * d[1];
                    if (endR < 0 || endR >= state.rows || endC < 0 || endC >= state.cols) continue;
                    int mine = 0;
                    int opp = 0;
                    for (int k = 0; k < 4; k++) {
                        int v = state.grid[r + k * d[0]][c + k * d[1]];
                        if (v == myPiece) mine++;
                        else if (v == oppPiece) opp++;
                    }
                    if (mine > 0 && opp == 0) score += (mine == 3 ? 25 : mine == 2 ? 5 : 1);
                    else if (opp > 0 && mine == 0) score -= (opp == 3 ? 28 : opp == 2 ? 5 : 1);
                }
            }
        }
        return score;
    }

    private boolean hasFourInARow(int r, int c, int piece) {
        int[][] dirs = {
            {0, 1}, {1, 0}, {1, 1}, {1, -1}
        };
        for (int[] d : dirs) {
            int count = 1;
            count += countDir(r, c, d[0], d[1], piece);
            count += countDir(r, c, -d[0], -d[1], piece);
            if (count >= 4) return true;
        }
        return false;
    }

    private int countDir(int r, int c, int dr, int dc, int piece) {
        int n = 0;
        int nr = r + dr;
        int nc = c + dc;
        while (nr >= 0 && nr < rows && nc >= 0 && nc < cols && grid[nr][nc] == piece) {
            n++;
            nr += dr;
            nc += dc;
        }
        return n;
    }
}
```

---

## Step 6: Implement the `GameModule` SPI (`ConnectFourModule.java`)

Notice every best practice demonstrated here:
- **Zero Bukkit/Fabric/NeoForge imports** — 100% pure `gamecraft-api`!
- **Per-session synchronization** (`synchronized (match)`) without holding locks across `session.end(...)`.
- **Non-blocking paced bot moves** using `services.scheduler().runAsync(...)`, a cleanly shut-down daemon `ScheduledExecutorService`, and `services.scheduler().runGlobal(...)`.
- **Active player UUID passed as `privatePlayerId`** to `services.boards().publish(...)` so Hotbar Slots 4–8, Bedrock auto-open forms, and `"YOUR TURN"` banners work identically on Paper AND Fabric/NeoForge!
- **Monotonic match timer support** reading `MatchTimerConfig.fromProperties(session.properties(), ID)`.
- **Full cleanup** in `onSessionEnd` and `onDisable` (so `/gc modules reload` never leaks threads or file handles!).

Create `src/main/java/com/example/connectfour/ConnectFourModule.java`:

```java
package com.example.connectfour;

import io.github.tis199.gamecraft.api.GameAction;
import io.github.tis199.gamecraft.api.GameCraftServices;
import io.github.tis199.gamecraft.api.GameModule;
import io.github.tis199.gamecraft.api.GameModuleContext;
import io.github.tis199.gamecraft.api.GameModuleDescriptor;
import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.GameSessionState;
import io.github.tis199.gamecraft.api.MatchTimerConfig;
import io.github.tis199.gamecraft.api.MenuOption;
import io.github.tis199.gamecraft.api.ModuleConfiguration;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Complete 3rd-party Connect Four module for GameCraft (API v1).
 * Works identically on Paper, Folia, Fabric, NeoForge, 2D Dialogs, 3D Tabletops, Bedrock, and Legacy Chat.
 */
public final class ConnectFourModule implements GameModule {
    public static final String ID = "connect-four";
    public static final String ACTION_DROP = "connect-four-drop";

    private static final GameModuleDescriptor DESCRIPTOR = new GameModuleDescriptor(
            ID,
            "Connect Four",
            "1.0.0",
            1, // Always declare the minimum GameCraft API version required (1)
            "Drop colored discs into a 7x6 vertical grid — first to connect four in a row wins!"
    );

    private volatile GameCraftServices services;
    private volatile long botDelayMs = 1100L;
    private volatile boolean allowDrawOffer = true;
    private volatile int defaultRows = 6;
    private volatile int defaultCols = 7;

    // Daemon scheduler for bot pacing & optional match clocks (shut down cleanly in onDisable!)
    private volatile ScheduledExecutorService tickerPool;
    private final Map<UUID, MatchState> matches = new ConcurrentHashMap<>();

    /** Public no-arg constructor required by java.util.ServiceLoader. */
    public ConnectFourModule() { }

    @Override
    public GameModuleDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public String author() {
        return "YourName";
    }

    @Override
    public int minPlayers() {
        return 2;
    }

    @Override
    public int maxPlayers() {
        return 2;
    }

    @Override
    public boolean supportsComputer() {
        return true;
    }

    @Override
    public List<String> supportedDifficulties() {
        return List.of("easy", "medium", "hard", "expert");
    }

    @Override
    public boolean supportsDrawOffer() {
        return allowDrawOffer;
    }

    @Override
    public void onLoad(GameModuleContext context) {
        this.services = context.services();
        ModuleConfiguration cfg = context.configuration();
        this.botDelayMs = Math.max(0L, Math.min(10_000L, cfg.getInt("bot-delay-ms", 1100)));
        this.allowDrawOffer = cfg.getBoolean("allow-draw-offer", true);
        this.defaultRows = Math.max(4, Math.min(8, cfg.getInt("rows", 6)));
        this.defaultCols = Math.max(4, Math.min(9, cfg.getInt("cols", 7)));
    }

    @Override
    public void onEnable() {
        this.tickerPool = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "ConnectFour-Ticker");
            t.setDaemon(true);
            return t;
        });
    }

    @Override
    public void onDisable() {
        for (MatchState state : matches.values()) {
            state.cancelScheduledTasks();
            if (services != null && services.boards() != null) {
                services.boards().clear(state.session.sessionId());
            }
        }
        matches.clear();
        ScheduledExecutorService pool = this.tickerPool;
        this.tickerPool = null;
        if (pool != null) {
            pool.shutdownNow();
        }
    }

    @Override
    public void onSessionStart(GameSession session) {
        MatchTimerConfig timerCfg = MatchTimerConfig.fromProperties(session.properties(), ID);
        MatchState match = new MatchState(session, new ConnectFourBoard(defaultRows, defaultCols), timerCfg);
        matches.put(session.sessionId(), match);

        String timerTag = timerCfg.isTimed()
                ? " <dark_gray>•</dark_gray> <#FFD43B>⏱ " + escapeMini(timerCfg.summaryLabel(ID)) + "</#FFD43B>"
                : "";

        session.broadcastPersonalized(viewerId ->
                "<gradient:#FF6B6B:#FFD43B><bold>✦ Connect Four Started!</bold></gradient> "
                        + coloredActor(session, 0, viewerId) + " <dark_gray>vs</dark_gray> "
                        + coloredActor(session, 1, viewerId) + timerTag);

        session.notifyToast(null, "table-generic",
                "<#FFD43B><bold>✦ Connect Four</bold></#FFD43B>",
                "<#63E6BE>First to connect 4 discs wins!</#63E6BE>",
                "info");

        synchronized (match) {
            match.startTurnClockLocked(System.nanoTime());
        }
        startClockTickerIfTimed(match);
        publishAndScheduleBot(match);
    }

    @Override
    public void onPlayerAction(GameAction action) {
        if (!ACTION_DROP.equals(action.type())) return;
        String choice = action.data().get("choice");
        if (choice == null || choice.isBlank()) return;

        MatchState match = findMatchForPlayer(action.playerId());
        if (match == null) return;
        GameSession session = match.session;
        if (session.state() != GameSessionState.IN_PROGRESS) return;

        // 1. Handle PvP Draw Offer (sent by Hotbar Slot 2 or 2D/Bedrock Draw button)
        if ("draw-offer".equals(choice)) {
            handleDrawOffer(match, action.playerId());
            return;
        }

        // 2. Parse column drop ("col:0" .. "col:6")
        if (!choice.startsWith("col:")) return;
        int col;
        try {
            col = Integer.parseInt(choice.substring(4));
        } catch (NumberFormatException ignored) {
            return;
        }

        boolean finishNow = false;
        UUID winnerUuid = null;
        String winnerName = null;
        int actingSeat;
        int landingRow;

        synchronized (match) {
            if (session.state() != GameSessionState.IN_PROGRESS || match.board.isGameOver()) return;
            actingSeat = match.board.currentSeat();
            UUID expectedHuman = humanAt(session, actingSeat);
            // Strict server-side authority: reject out-of-turn or spectator actions!
            if (expectedHuman == null || !expectedHuman.equals(action.playerId())) {
                session.sendActionBar(action.playerId(), "<#FFD43B>⏳ Wait for your turn!</#FFD43B>");
                return;
            }
            landingRow = match.board.drop(col);
            if (landingRow < 0) {
                session.sendActionBar(action.playerId(), "<#FF6B6B>⚠ Column " + (col + 1) + " is full!</#FF6B6B>");
                return;
            }
            match.drawOfferedBySeat = -1; // Any move cancels a pending draw offer
            match.onMoveCompletedLocked(actingSeat, System.nanoTime());
            match.lastMoveSummary = plainActor(session, actingSeat, null) + " dropped in Column " + (col + 1);
            match.turnVersion++;

            if (match.board.isGameOver()) {
                finishNow = true;
                if (match.board.winnerSeat() >= 0) {
                    winnerUuid = humanAt(session, match.board.winnerSeat());
                    winnerName = winnerUuid != null ? session.playerName(winnerUuid) : botName(session, match.board.winnerSeat());
                }
            } else {
                match.startTurnClockLocked(System.nanoTime());
            }
        }

        // Play feedback outside the lock
        session.playSound(null, "minecraft:block.amethyst_block.place", 0.75f, actingSeat == 0 ? 1.15f : 0.95f);
        announceMove(session, actingSeat, col);

        if (finishNow) {
            // Publish final board briefly, then end the session OUTSIDE synchronized(match)!
            publishScene(match);
            endMatchSafely(match, winnerUuid, winnerName);
        } else {
            publishAndScheduleBot(match);
        }
    }

    @Override
    public void onSessionEnd(GameSession session) {
        MatchState removed = matches.remove(session.sessionId());
        if (removed != null) {
            removed.cancelScheduledTasks();
        }
        if (services != null && services.boards() != null) {
            services.boards().clear(session.sessionId());
        }
    }

    private void handleDrawOffer(MatchState match, UUID senderId) {
        GameSession session = match.session;
        if (!allowDrawOffer || session.isComputerOpponent() || session.players().size() < 2) return;
        int senderSeat = session.seatOf(senderId);
        if (senderSeat < 0) return;

        boolean agreed = false;
        synchronized (match) {
            if (session.state() != GameSessionState.IN_PROGRESS || match.board.isGameOver()) return;
            if (match.drawOfferedBySeat == senderSeat) {
                session.sendMessage(senderId, "<gray>You already offered a draw. Waiting for opponent.</gray>");
                return;
            }
            if (match.drawOfferedBySeat >= 0) {
                agreed = true;
            } else {
                match.drawOfferedBySeat = senderSeat;
            }
        }

        if (agreed) {
            session.broadcastMessage("<#FFD43B>🤝 Both players agreed to a draw!</#FFD43B>");
            endMatchSafely(match, null, null);
        } else {
            session.broadcastPersonalized(viewerId -> viewerId.equals(senderId)
                    ? "<#FFD43B>🤝 You offered a draw.</#FFD43B>"
                    : "<#FFD43B>🤝 " + escapeMini(session.playerName(senderId))
                    + " offered a draw! Click <bold>Accept Draw</bold> (Hotbar Slot 2) to accept.</#FFD43B>");
            publishScene(match);
        }
    }

    private void publishAndScheduleBot(MatchState match) {
        publishScene(match);

        GameSession session = match.session;
        int currentSeat;
        long expectedVersion;
        ConnectFourBoard snapshot;
        synchronized (match) {
            if (session.state() != GameSessionState.IN_PROGRESS || match.board.isGameOver()) return;
            currentSeat = match.board.currentSeat();
            if (humanAt(session, currentSeat) != null) return; // Human's turn
            expectedVersion = match.turnVersion;
            snapshot = match.board.copy();
        }

        // Compute bot move asynchronously, then pause botDelayMs so humans can follow comfortably
        Runnable computeAndSchedule = () -> {
            if (session.state() != GameSessionState.IN_PROGRESS) return;
            int chosenCol = snapshot.chooseBotColumn(session.difficulty());
            if (chosenCol < 0) return;

            Runnable applyBotMove = () -> applyBotChoice(match, currentSeat, chosenCol, expectedVersion);
            ScheduledExecutorService pool = this.tickerPool;
            if (botDelayMs <= 0L || pool == null || pool.isShutdown()) {
                runOnMain(applyBotMove);
            } else {
                ScheduledFuture<?> future = pool.schedule(() -> runOnMain(applyBotMove), botDelayMs, TimeUnit.MILLISECONDS);
                match.setPendingBotTask(future);
            }
        };

        if (services != null && services.scheduler() != null) {
            services.scheduler().runAsync(computeAndSchedule);
        } else {
            computeAndSchedule.run();
        }
    }

    private void applyBotChoice(MatchState match, int expectedSeat, int chosenCol, long expectedVersion) {
        GameSession session = match.session;
        boolean finishNow = false;
        UUID winnerUuid = null;
        String winnerName = null;

        synchronized (match) {
            if (session.state() != GameSessionState.IN_PROGRESS || match.board.isGameOver()) return;
            if (match.turnVersion != expectedVersion || match.board.currentSeat() != expectedSeat) return;

            int row = match.board.drop(chosenCol);
            if (row < 0) return;
            match.lastMoveSummary = botName(session, expectedSeat) + " dropped in Column " + (chosenCol + 1);
            match.turnVersion++;

            if (match.board.isGameOver()) {
                finishNow = true;
                if (match.board.winnerSeat() >= 0) {
                    winnerUuid = humanAt(session, match.board.winnerSeat());
                    winnerName = winnerUuid != null ? session.playerName(winnerUuid) : botName(session, match.board.winnerSeat());
                }
            } else {
                match.startTurnClockLocked(System.nanoTime());
            }
        }

        session.playSound(null, "minecraft:block.amethyst_block.place", 0.75f, 0.9f);
        announceMove(session, expectedSeat, chosenCol);

        if (finishNow) {
            publishScene(match);
            endMatchSafely(match, winnerUuid, winnerName);
        } else {
            publishAndScheduleBot(match);
        }
    }

    private void publishScene(MatchState match) {
        GameSession session = match.session;
        if (session.state() != GameSessionState.IN_PROGRESS) return;

        int activeSeat;
        UUID activeHuman;
        String title;
        List<MenuOption> options = new ArrayList<>();
        float timerProgress;
        boolean timerUrgent;
        String timerBadge;
        String lastMove;

        synchronized (match) {
            activeSeat = match.board.currentSeat();
            activeHuman = humanAt(session, activeSeat);
            String activeLabel = activeHuman != null
                    ? session.playerName(activeHuman) + "'s Turn (" + seatColorName(activeSeat) + ")"
                    : botName(session, activeSeat) + " is thinking...";
            title = "Connect Four • " + activeLabel;

            List<String> statusLines = new ArrayList<>();
            statusLines.add("Turn: " + activeLabel + " | Moves: " + match.board.moveCount());
            if (!match.lastMoveSummary.isEmpty()) {
                statusLines.add("Last: " + match.lastMoveSummary);
            }
            if (match.timerCfg.isTimed()) {
                statusLines.add("Clock: " + match.formatPlainClockLocked());
            }
            statusLines.addAll(match.board.renderLines());
            statusLines.add("Legend: R = Red (P1), Y = Yellow (P2), [X] = Last Drop");

            // Note: Keep status.description() <= 12 lines so every line renders in 2D Dialogs!
            options.add(new MenuOption("status", activeLabel, statusLines));

            // Add playable column buttons (max 7 columns -> fits nicely inside 3D's 12-pad limit!)
            if (activeHuman != null && !match.board.isGameOver()) {
                for (int col : match.board.legalColumns()) {
                    options.add(new MenuOption(
                            "col:" + col,
                            "Drop Col " + (col + 1),
                            List.of("Drop your " + seatColorName(activeSeat) + " disc into column " + (col + 1))
                    ));
                }
            }

            // Include draw-offer option in PvP so 2D Dialogs & Hotbar Slot 2 expose Offer/Accept Draw
            if (allowDrawOffer && !session.isComputerOpponent() && session.players().size() >= 2 && !match.board.isGameOver()) {
                String drawLabel = (match.drawOfferedBySeat >= 0 && match.drawOfferedBySeat != activeSeat)
                        ? "Accept Draw" : "Offer Draw";
                options.add(new MenuOption("draw-offer", drawLabel, List.of("Offer or accept a mutual draw")));
            }

            timerProgress = match.timerProgressLocked(System.nanoTime());
            timerUrgent = match.isTimerUrgentLocked(System.nanoTime());
            timerBadge = match.timerBadgeMiniLocked(System.nanoTime());
            lastMove = match.lastMoveSummary;
        }

        // CRITICAL CROSS-PLATFORM RULE:
        // Pass activeHuman (not null!) as privatePlayerId on human turns so Hotbar Slots 4-8,
        // Bedrock auto-open Forms, and "YOUR TURN" banners work identically on Paper AND Fabric/NeoForge!
        if (services != null && services.boards() != null) {
            services.boards().publish(session, activeHuman, title, options, ACTION_DROP);
        }

        // Update BossBar + TabList HUD for every participant
        final int finalActiveSeat = activeSeat;
        final String finalBadge = timerBadge;
        final String finalLast = lastMove;
        session.updateMatchHud(
                activeHuman,
                timerProgress,
                timerUrgent,
                viewerId -> {
                    boolean yourTurn = viewerId != null && viewerId.equals(activeHuman);
                    String turnText = yourTurn
                            ? "<#51CF66><bold>✦ YOUR TURN (" + seatColorName(finalActiveSeat) + ")</bold></#51CF66>"
                            : "<#FFD43B>⏳ " + coloredActor(session, finalActiveSeat, viewerId) + "'s Turn</#FFD43B>";
                    return finalBadge.isEmpty() ? turnText : turnText + " <dark_gray>•</dark_gray> " + finalBadge;
                },
                viewerId -> {
                    List<String> roster = new ArrayList<>();
                    for (int seat = 0; seat < 2; seat++) {
                        String arrow = seat == finalActiveSeat ? "<#51CF66>▶ </#51CF66>" : "  ";
                        roster.add(arrow + coloredActor(session, seat, viewerId));
                    }
                    if (!finalLast.isEmpty()) {
                        roster.add("<gray>Last: " + escapeMini(finalLast) + "</gray>");
                    }
                    return roster;
                }
        );
    }

    private void startClockTickerIfTimed(MatchState match) {
        if (!match.timerCfg.isTimed()) return;
        ScheduledExecutorService pool = this.tickerPool;
        if (pool == null || pool.isShutdown()) return;

        ScheduledFuture<?> future = pool.scheduleAtFixedRate(() -> {
            try {
                if (match.session.state() != GameSessionState.IN_PROGRESS) {
                    match.cancelScheduledTasks();
                    return;
                }
                boolean timedOut = false;
                boolean secondChanged = false;
                int timedOutSeat = -1;
                boolean warn10s = false;
                synchronized (match) {
                    long now = System.nanoTime();
                    if (!match.clockRunning || match.board.isGameOver()) return;
                    long elapsedMs = Math.max(0L, (now - match.lastClockNanos) / 1_000_000L);
                    if (elapsedMs == 0L) return;
                    match.lastClockNanos = now;
                    match.deductClockLocked(elapsedMs);
                    long rem = match.activeRemainingMsLocked(now);
                    int sec = (int) ((rem + 999L) / 1000L);
                    if (rem <= 0L) {
                        timedOut = true;
                        timedOutSeat = match.board.currentSeat();
                        match.clockRunning = false;
                    } else if (sec != match.lastDisplayedSecond) {
                        match.lastDisplayedSecond = sec;
                        secondChanged = true;
                        if (sec == 10 && !match.warned10s) {
                            match.warned10s = true;
                            warn10s = true;
                        }
                    }
                }
                if (timedOut) {
                    final int seat = timedOutSeat;
                    runOnMain(() -> handleTimeout(match, seat));
                } else if (secondChanged) {
                    final boolean sendWarn = warn10s;
                    runOnMain(() -> {
                        if (match.session.state() != GameSessionState.IN_PROGRESS) return;
                        if (sendWarn) {
                            UUID target = humanAt(match.session, match.board.currentSeat());
                            match.session.playSound(target, "minecraft:block.note_block.pling", 0.75f, 1.35f);
                            match.session.notifyToast(target, "table-generic",
                                    "<#FF6B6B><bold>⏱ Low Time (10s)!</bold></#FF6B6B>",
                                    "<#FFD43B>Drop a disc before your clock expires!</#FFD43B>",
                                    "warning");
                        }
                        publishScene(match);
                    });
                }
            } catch (Throwable ignored) {
                // Never allow an uncaught exception to terminate ScheduledExecutorService
            }
        }, 250L, 250L, TimeUnit.MILLISECONDS);
        match.setClockTask(future);
    }

    private void handleTimeout(MatchState match, int seat) {
        GameSession session = match.session;
        if (session.state() != GameSessionState.IN_PROGRESS) return;

        MatchTimerConfig.TimeoutBehavior behavior = match.timerCfg.timeoutBehavior();
        if (behavior == MatchTimerConfig.TimeoutBehavior.AUTO_MOVE
                || behavior == MatchTimerConfig.TimeoutBehavior.SKIP_TURN) {
            int autoCol;
            synchronized (match) {
                List<Integer> legal = match.board.legalColumns();
                if (legal.isEmpty()) return;
                autoCol = legal.get(0);
                // Grant 5s grace in PLAYER_CLOCK so a flagged player doesn't instantly re-flag
                if (match.timerCfg.mode() == MatchTimerConfig.Mode.PLAYER_CLOCK && match.seatClockMs[seat] <= 0L) {
                    match.seatClockMs[seat] = 5_000L;
                }
            }
            session.broadcastPersonalized(v -> "<#FFD43B>⏱ Time expired for "
                    + coloredActor(session, seat, v) + " — auto-dropped in Column " + (autoCol + 1) + "!</#FFD43B>");
            applyBotChoice(match, seat, autoCol, match.turnVersion);
            return;
        }

        // Default: ELIMINATE (opponent wins)
        int winnerSeat = 1 - seat;
        UUID winnerUuid = humanAt(session, winnerSeat);
        String winnerName = winnerUuid != null ? session.playerName(winnerUuid) : botName(session, winnerSeat);
        session.broadcastPersonalized(v -> "<#FF6B6B>⏱ Time expired for " + coloredActor(session, seat, v) + "!</#FF6B6B>");
        endMatchSafely(match, winnerUuid, winnerName);
    }

    private void announceMove(GameSession session, int seat, int col) {
        session.broadcastPersonalized(viewerId -> coloredActor(session, seat, viewerId)
                + " <gray>dropped a disc in</gray> <#FFD43B>Column " + (col + 1) + "</#FFD43B><gray>.</gray>");
    }

    private void endMatchSafely(MatchState match, UUID winnerUuid, String winnerName) {
        match.cancelScheduledTasks();
        if (winnerUuid != null) {
            match.session.end(winnerUuid);
        } else if (winnerName != null && !winnerName.isBlank()) {
            match.session.end(null, winnerName);
        } else {
            match.session.end(null);
        }
    }

    private void runOnMain(Runnable task) {
        if (services != null && services.scheduler() != null) {
            services.scheduler().runGlobal(task);
        } else {
            task.run();
        }
    }

    private MatchState findMatchForPlayer(UUID playerId) {
        for (MatchState state : matches.values()) {
            if (state.session.players().contains(playerId)) return state;
        }
        return null;
    }

    private static UUID humanAt(GameSession session, int seat) {
        for (UUID pid : session.players()) {
            if (session.seatOf(pid) == seat) return pid;
        }
        return null;
    }

    private static String botName(GameSession session, int seat) {
        return seat == 0 ? "Bot Atlas" : "Bot Nova";
    }

    private static String seatColorName(int seat) {
        return seat == 0 ? "Red" : "Yellow";
    }

    private static String plainActor(GameSession session, int seat, UUID viewerId) {
        UUID human = humanAt(session, seat);
        if (human != null) {
            return human.equals(viewerId) ? "You" : session.playerName(human);
        }
        return botName(session, seat);
    }

    private static String coloredActor(GameSession session, int seat, UUID viewerId) {
        UUID human = humanAt(session, seat);
        String name;
        if (human != null && human.equals(viewerId)) {
            name = "<bold><#51CF66>You</#51CF66></bold>";
        } else if (human != null) {
            name = "<bold><#4DABF7>" + escapeMini(session.playerName(human)) + "</#4DABF7></bold>";
        } else {
            name = "<bold><#FF922B>" + escapeMini(botName(session, seat)) + "</#FF922B></bold>";
        }
        String colorHex = seat == 0 ? "#FF6B6B" : "#FFD43B";
        return name + " <dark_gray>(</dark_gray><" + colorHex + ">" + seatColorName(seat) + "</" + colorHex + "><dark_gray>)</dark_gray>";
    }

    private static String escapeMini(String value) {
        if (value == null || value.isEmpty()) return "";
        return value.replace("\\", "\\\\").replace("<", "\\<");
    }

    private static final class MatchState {
        final GameSession session;
        final ConnectFourBoard board;
        final MatchTimerConfig timerCfg;
        final long[] seatClockMs = new long[2];
        long turnRemainingMs;
        long matchRemainingMs;
        long lastClockNanos;
        boolean clockRunning;
        int lastDisplayedSecond = -1;
        boolean warned10s;
        int drawOfferedBySeat = -1;
        long turnVersion = 0;
        String lastMoveSummary = "";
        volatile ScheduledFuture<?> pendingBotTask;
        volatile ScheduledFuture<?> clockTask;

        MatchState(GameSession session, ConnectFourBoard board, MatchTimerConfig timerCfg) {
            this.session = session;
            this.board = board;
            this.timerCfg = timerCfg == null ? MatchTimerConfig.unlimited() : timerCfg;
            this.seatClockMs[0] = this.timerCfg.initialSeconds() * 1000L;
            this.seatClockMs[1] = this.timerCfg.initialSeconds() * 1000L;
            this.turnRemainingMs = this.timerCfg.moveSeconds() * 1000L;
            this.matchRemainingMs = this.timerCfg.initialSeconds() * 1000L;
        }

        void startTurnClockLocked(long nowNanos) {
            if (!timerCfg.isTimed()) return;
            this.lastClockNanos = nowNanos;
            boolean humanTurn = humanAt(session, board.currentSeat()) != null;
            if (timerCfg.mode() == MatchTimerConfig.Mode.PER_MOVE) {
                this.turnRemainingMs = timerCfg.moveSeconds() * 1000L;
                this.clockRunning = humanTurn;
                this.warned10s = false;
            } else if (timerCfg.mode() == MatchTimerConfig.Mode.PLAYER_CLOCK) {
                this.clockRunning = humanTurn && seatClockMs[board.currentSeat()] > 0L;
            } else if (timerCfg.mode() == MatchTimerConfig.Mode.MATCH_LIMIT) {
                this.clockRunning = matchRemainingMs > 0L;
            }
            this.lastDisplayedSecond = (int) ((activeRemainingMsLocked(nowNanos) + 999L) / 1000L);
        }

        void onMoveCompletedLocked(int seat, long nowNanos) {
            if (!timerCfg.isTimed()) return;
            if (timerCfg.mode() == MatchTimerConfig.Mode.PLAYER_CLOCK && timerCfg.incrementSeconds() > 0 && seatClockMs[seat] > 0L) {
                seatClockMs[seat] += timerCfg.incrementSeconds() * 1000L;
            }
            if (timerCfg.mode() != MatchTimerConfig.Mode.MATCH_LIMIT) {
                clockRunning = false;
            }
            lastClockNanos = nowNanos;
        }

        void deductClockLocked(long elapsedMs) {
            switch (timerCfg.mode()) {
                case PER_MOVE -> turnRemainingMs = Math.max(0L, turnRemainingMs - elapsedMs);
                case PLAYER_CLOCK -> seatClockMs[board.currentSeat()] = Math.max(0L, seatClockMs[board.currentSeat()] - elapsedMs);
                case MATCH_LIMIT -> matchRemainingMs = Math.max(0L, matchRemainingMs - elapsedMs);
                default -> { }
            }
        }

        long activeRemainingMsLocked(long nowNanos) {
            if (!timerCfg.isTimed()) return Long.MAX_VALUE;
            long pending = clockRunning ? Math.max(0L, (nowNanos - lastClockNanos) / 1_000_000L) : 0L;
            return switch (timerCfg.mode()) {
                case PER_MOVE -> Math.max(0L, turnRemainingMs - pending);
                case PLAYER_CLOCK -> Math.max(0L, seatClockMs[board.currentSeat()] - pending);
                case MATCH_LIMIT -> Math.max(0L, matchRemainingMs - pending);
                default -> Long.MAX_VALUE;
            };
        }

        float timerProgressLocked(long nowNanos) {
            if (!timerCfg.isTimed()) return 1.0f;
            long base = Math.max(1_000L, timerCfg.mode() == MatchTimerConfig.Mode.PER_MOVE
                    ? timerCfg.moveSeconds() * 1000L : timerCfg.initialSeconds() * 1000L);
            return Math.max(0.0f, Math.min(1.0f, (float) activeRemainingMsLocked(nowNanos) / (float) base));
        }

        boolean isTimerUrgentLocked(long nowNanos) {
            return timerCfg.isTimed() && clockRunning && activeRemainingMsLocked(nowNanos) <= 10_000L;
        }

        String timerBadgeMiniLocked(long nowNanos) {
            if (!timerCfg.isTimed()) return "";
            long rem = activeRemainingMsLocked(nowNanos);
            String fmt = MatchTimerConfig.formatClock(rem);
            if (!clockRunning) return "<#ADB5BD>⏱ " + fmt + "</#ADB5BD>";
            return rem <= 10_000L ? "<bold><#FF6B6B>⚠ " + fmt + "</#FF6B6B></bold>" : "<#63E6BE>⏱ " + fmt + "</#63E6BE>";
        }

        String formatPlainClockLocked() {
            if (timerCfg.mode() == MatchTimerConfig.Mode.PLAYER_CLOCK) {
                return "Red " + MatchTimerConfig.formatClock(seatClockMs[0])
                        + " • Yellow " + MatchTimerConfig.formatClock(seatClockMs[1]);
            }
            return MatchTimerConfig.formatClock(activeRemainingMsLocked(System.nanoTime()));
        }

        void setPendingBotTask(ScheduledFuture<?> next) {
            ScheduledFuture<?> prev = this.pendingBotTask;
            this.pendingBotTask = next;
            if (prev != null) prev.cancel(false);
        }

        void setClockTask(ScheduledFuture<?> next) {
            ScheduledFuture<?> prev = this.clockTask;
            this.clockTask = next;
            if (prev != null) prev.cancel(false);
        }

        void cancelScheduledTasks() {
            setPendingBotTask(null);
            setClockTask(null);
        }
    }
}
```

---

## Step 7: Write Fast Automated JUnit 5 Tests (`ConnectFourModuleTest.java`)

Because GameCraft modules depend ONLY on `gamecraft-api`, you can test the entire module lifecycle — `ServiceLoader` discovery, moves, illegal clicks, draw offers, AI replies, and wins — **in under 100ms without ever launching Minecraft**.

Create `src/test/java/com/example/connectfour/ConnectFourModuleTest.java`:

```java
package com.example.connectfour;

import io.github.tis199.gamecraft.api.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

final class ConnectFourModuleTest {

    @Test
    void serviceLoaderDiscoversModule() {
        List<GameModule> found = new ArrayList<>();
        ServiceLoader.load(GameModule.class).forEach(found::add);
        assertTrue(found.stream().anyMatch(m -> ConnectFourModule.ID.equals(m.descriptor().id())),
                "META-INF/services/io.github.tis199.gamecraft.api.GameModule must register ConnectFourModule");
    }

    @Test
    void twoPlayerPvpWinAndCleanup(@TempDir Path tempDir) {
        FakeBoardService boards = new FakeBoardService();
        ConnectFourModule module = new ConnectFourModule();
        module.onLoad(new GameModuleContext(tempDir, emptyConfig(), fakeServices(boards)));
        module.onEnable();

        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        FakeSession session = new FakeSession(ConnectFourModule.ID, List.of(alice, bob), 2, false);

        module.onSessionStart(session);
        assertEquals(alice, boards.lastPrivatePlayer.get());
        assertTrue(boards.lastOptions.get().stream().anyMatch(o -> o.id().equals("col:0")));

        // Alice plays col 0, Bob plays col 1, repeated until Alice connects 4 vertically in col 0
        for (int turn = 0; turn < 3; turn++) {
            module.onPlayerAction(new GameAction(ConnectFourModule.ACTION_DROP, alice, Map.of("choice", "col:0")));
            module.onPlayerAction(new GameAction(ConnectFourModule.ACTION_DROP, bob, Map.of("choice", "col:1")));
        }
        // Out-of-turn click by Bob must be ignored
        module.onPlayerAction(new GameAction(ConnectFourModule.ACTION_DROP, bob, Map.of("choice", "col:1")));
        assertEquals(GameSessionState.IN_PROGRESS, session.state());

        // Winning 4th disc for Alice
        module.onPlayerAction(new GameAction(ConnectFourModule.ACTION_DROP, alice, Map.of("choice", "col:0")));
        assertEquals(GameSessionState.FINISHED, session.state());
        assertEquals(alice, session.winner);

        module.onSessionEnd(session);
        module.onDisable();
        assertTrue(boards.clearedSessions.contains(session.sessionId()));
    }

    @Test
    void botRepliesImmediatelyWhenBotDelayZero(@TempDir Path tempDir) {
        FakeBoardService boards = new FakeBoardService();
        ConnectFourModule module = new ConnectFourModule();
        // Override bot-delay-ms = 0 in test config so bot replies synchronously
        ModuleConfiguration zeroDelayCfg = new ModuleConfiguration() {
            @Override public Optional<String> getString(String path) { return Optional.empty(); }
            @Override public boolean getBoolean(String path, boolean def) { return def; }
            @Override public int getInt(String path, int def) { return "bot-delay-ms".equals(path) ? 0 : def; }
            @Override public List<String> getStringList(String path) { return List.of(); }
        };
        module.onLoad(new GameModuleContext(tempDir, zeroDelayCfg, fakeServices(boards)));
        module.onEnable();

        UUID player = UUID.randomUUID();
        FakeSession session = new FakeSession(ConnectFourModule.ID, List.of(player), 2, true);
        module.onSessionStart(session);

        module.onPlayerAction(new GameAction(ConnectFourModule.ACTION_DROP, player, Map.of("choice", "col:3")));
        // After player drops in col 3, bot replies immediately and hands turn back to player
        assertEquals(player, boards.lastPrivatePlayer.get());
        assertEquals(GameSessionState.IN_PROGRESS, session.state());

        module.onSessionEnd(session);
        module.onDisable();
    }

    // ---- Minimal Reusable Test Harness ----

    private static ModuleConfiguration emptyConfig() {
        return new ModuleConfiguration() {
            @Override public Optional<String> getString(String path) { return Optional.empty(); }
            @Override public boolean getBoolean(String path, boolean def) { return def; }
            @Override public int getInt(String path, int def) { return def; }
            @Override public List<String> getStringList(String path) { return List.of(); }
        };
    }

    private static GameCraftServices fakeServices(FakeBoardService boards) {
        GameScheduler syncScheduler = new GameScheduler() {
            @Override public void runGlobal(Runnable task) { task.run(); }
            @Override public void runAsync(Runnable task) { task.run(); }
            @Override public void runAt(GameLocation loc, Runnable task) { task.run(); }
            @Override public void runForEntity(UUID id, Runnable task, Runnable retired) { task.run(); }
        };
        StorageService memStorage = new StorageService() {
            private final Map<String, byte[]> data = new HashMap<>();
            @Override public CompletionStage<Optional<byte[]>> get(String ns, String key) { return CompletableFuture.completedFuture(Optional.ofNullable(data.get(ns + ":" + key))); }
            @Override public CompletionStage<Void> put(String ns, String key, byte[] val) { data.put(ns + ":" + key, val); return CompletableFuture.completedFuture(null); }
            @Override public CompletionStage<Void> remove(String ns, String key) { data.remove(ns + ":" + key); return CompletableFuture.completedFuture(null); }
        };
        AiService disabledAi = new AiService() {
            @Override public boolean isEnabled() { return false; }
            @Override public CompletionStage<AiResponse> generate(AiRequest req) { return CompletableFuture.failedFuture(new IllegalStateException("disabled")); }
        };
        return new GameCraftServices() {
            @Override public GameScheduler scheduler() { return syncScheduler; }
            @Override public MenuService menus() { return (p, m, c) -> { }; }
            @Override public FurnitureService furniture() { return null; }
            @Override public StorageService storage() { return memStorage; }
            @Override public AiService ai() { return disabledAi; }
            @Override public GameSessionManager sessions() { return null; }
            @Override public GameBoardService boards() { return boards; }
        };
    }

    private static final class FakeBoardService implements GameBoardService {
        final AtomicReference<UUID> lastPrivatePlayer = new AtomicReference<>();
        final AtomicReference<List<MenuOption>> lastOptions = new AtomicReference<>(List.of());
        final Set<UUID> clearedSessions = new HashSet<>();

        @Override
        public void publish(GameSession session, UUID privatePlayerId, String title, List<MenuOption> options, String actionType) {
            lastPrivatePlayer.set(privatePlayerId);
            lastOptions.set(List.copyOf(options));
        }

        @Override
        public void clear(UUID sessionId) {
            clearedSessions.add(sessionId);
        }
    }

    private static final class FakeSession implements GameSession {
        private final UUID id = UUID.randomUUID();
        private final String moduleId;
        private final List<UUID> players;
        private final int totalPlayers;
        private final boolean computerOpponent;
        private GameSessionState state = GameSessionState.IN_PROGRESS;
        UUID winner;
        String winnerDisplayName;

        FakeSession(String moduleId, List<UUID> players, int totalPlayers, boolean computerOpponent) {
            this.moduleId = moduleId;
            this.players = List.copyOf(players);
            this.totalPlayers = totalPlayers;
            this.computerOpponent = computerOpponent;
        }

        @Override public UUID sessionId() { return id; }
        @Override public String moduleId() { return moduleId; }
        @Override public List<UUID> players() { return players; }
        @Override public int totalPlayers() { return totalPlayers; }
        @Override public String difficulty() { return "medium"; }
        @Override public GameLocation origin() { return new GameLocation(UUID.randomUUID(), 0, 64, 0); }
        @Override public boolean isComputerOpponent() { return computerOpponent; }
        @Override public GameSessionState state() { return state; }
        @Override public void sendAction(GameAction action) { }
        @Override public void broadcastMessage(String message) { }
        @Override public void sendMessage(UUID playerId, String message) { }
        @Override public void end(UUID winner) { end(winner, null); }
        @Override public void end(UUID winner, String winnerDisplayName) {
            this.state = GameSessionState.FINISHED;
            this.winner = winner;
            this.winnerDisplayName = winnerDisplayName;
        }
    }
}
```

---

## Step 8: Build, Test & Deploy Into Minecraft!

### 8.1 Build & Run Unit Tests

```bash
# Gradle
./gradlew test jar
# Output: build/libs/connect-four.jar

# Maven
mvn clean package
# Output: target/connect-four.jar
```

### 8.2 Install on Paper / Folia

1. Copy `build/libs/connect-four.jar` into:
   ```text
   plugins/GameCraft/modules/third-party/connect-four.jar
   ```
2. Start your server (or if it is already running with 0 active matches, run `/gc thirdparty enable` in-game or from console).
3. Verify it loaded:
   ```text
   /gc modules thirdparty
   /gc modules info connect-four
   ```
   You should see:
   - Origin: `3rd-Party`
   - Status: `LOADED` (`3rd-party module active`)
   - Author: `YourName`
4. Check that `plugins/GameCraft/games/connect-four.yml` was auto-generated from your `gamecraft-defaults.yml`.
5. Run **`/gc play`** (or **`/gc play connect-four computer medium`**) and play!
   - **Vanilla Java**: Opens the interactive 2D Dialog with your 7×6 grid and 7 column buttons!
   - **Modded Java (Fabric / NeoForge)**: Spawns a 3×3 `table-generic` tabletop with 7 clickable 3D pads AND Hotbar quick actions!
   - **Bedrock (Geyser)**: Opens a Cumulus `SimpleForm` with your grid status and column buttons!

### 8.3 Install on Fabric / NeoForge (Singleplayer, LAN, or Dedicated Server)

1. Copy the **exact same `connect-four.jar`** into:
   ```text
   config/gamecraft/modules/third-party/connect-four.jar
   ```
   *(In Singleplayer, this is `.minecraft/config/gamecraft/modules/third-party/connect-four.jar`.)*
2. Run `/gc thirdparty enable` in-game (Singleplayer world owners have admin access even with **Allow Cheats: OFF**!) — or set `modules.third-party.enabled: true` in `config/gamecraft/config.yml` and run `/gc modules reload`.
3. Open `logs/latest.log` to inspect any module startup or runtime messages — all GameCraft logs bridge directly into Minecraft's SLF4J log.

### 8.4 Fast Dev Iteration Loop (No Restarts!)

Whenever you edit your module code:
1. Finish or `/gc forfeit` any active match.
2. Run `./gradlew jar` and copy the new `connect-four.jar` over the old file in `modules/third-party/`.
3. Run `/gc modules reload` in Minecraft — GameCraft unloads your old classloader and loads your updated JAR in under a second!

---

## Where to Go Next

- **[Complete `gamecraft-api` Reference](api-reference.md)** — Dive into every single method, service, timer option, and platform difference across all 27 SPI types.
- **[Rendering, UI, Icons, HUDs & Protocol](rendering-ui-and-protocol.md)** — Master Hotbar icons, all 64 custom pixel-art emojis, MiniMessage formatting, 3D tabletop bounds, and optional Bedrock `.mcpack` extensions.
- **[Advanced Patterns, Testing & Publishing](advanced-patterns-and-publishing.md)** — Learn Folia thread safety, 3+ player forfeit handling, `StorageService` persistence, security hardening, and publishing your module to the community.
