import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.*;
import java.util.concurrent.Executors;

public class App {
    static final String DB = "jdbc:sqlite:tickets.db";
    static final List<String> PRIORITIES = List.of("High", "Medium", "Low");
    static final List<String> STATUSES = List.of("Open", "In Progress", "Closed");

    public static void main(String[] args) throws Exception {
        Class.forName("org.sqlite.JDBC");
        run("CREATE TABLE IF NOT EXISTS tickets(id INTEGER PRIMARY KEY, title TEXT NOT NULL,"
          + " priority TEXT NOT NULL, status TEXT NOT NULL DEFAULT 'Open',"
          + " created TEXT DEFAULT CURRENT_TIMESTAMP)");
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/", App::handle);
        server.setExecutor(Executors.newFixedThreadPool(4));
        server.start();
        System.out.println("Running on port " + port);
    }

    // PreparedStatement keeps user input out of the SQL text
    static void run(String sql, Object... values) throws SQLException {
        try (Connection c = DriverManager.getConnection(DB); PreparedStatement p = c.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) p.setObject(i + 1, values[i]);
            p.executeUpdate();
        }
    }

    static void handle(HttpExchange x) throws IOException {
        try {
            String path = x.getRequestURI().getPath();
            if (x.getRequestMethod().equals("POST")) {
                Map<String, String> f = form(x);
                if (path.equals("/add")) {
                    String title = f.getOrDefault("title", "").trim();
                    String priority = f.getOrDefault("priority", "");
                    if (!title.isEmpty() && title.length() <= 100 && PRIORITIES.contains(priority))
                        run("INSERT INTO tickets(title, priority) VALUES(?, ?)", title, priority);
                } else if (path.equals("/status") && STATUSES.contains(f.getOrDefault("status", ""))) {
                    run("UPDATE tickets SET status = ? WHERE id = ?", f.get("status"), Integer.parseInt(f.get("id")));
                }
                x.getResponseHeaders().set("Location", "/");
                x.sendResponseHeaders(303, -1);
                return;
            }
            byte[] body = page(x.getRequestURI().getQuery()).getBytes(StandardCharsets.UTF_8);
            x.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
            x.sendResponseHeaders(200, body.length);
            x.getResponseBody().write(body);
        } catch (Exception e) {
            e.printStackTrace();
            x.sendResponseHeaders(500, -1);
        } finally {
            x.close();
        }
    }

    static Map<String, String> form(HttpExchange x) throws IOException {
        Map<String, String> map = new HashMap<>();
        String body = new String(x.getRequestBody().readNBytes(2000), StandardCharsets.UTF_8);
        for (String pair : body.split("&")) {
            String[] kv = pair.split("=", 2);
            if (kv.length == 2) map.put(kv[0], URLDecoder.decode(kv[1], StandardCharsets.UTF_8));
        }
        return map;
    }

    static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    static String options(List<String> items, String selected) {
        StringBuilder b = new StringBuilder();
        for (String i : items) b.append("<option").append(i.equals(selected) ? " selected" : "").append(">").append(i).append("</option>");
        return b.toString();
    }

    static final String STYLE = """
        <style>
        *{box-sizing:border-box}
        body{margin:0;min-height:100vh;font-family:system-ui,sans-serif;color:#14262b;
             background:radial-gradient(circle at 50% 0,#27727c,#0f333a 70%) fixed}
        main{max-width:960px;margin:auto;padding:28px 16px}
        h1{color:#fff;font-size:2.2rem;text-shadow:0 2px 0 #0b262b,0 5px 0 #08191d,0 12px 18px #0008}
        .add,.tile,.ticket{background:#fff;border-radius:12px;box-shadow:0 2px 0 #c9d6d8,0 6px 0 #9fb4b8,0 18px 28px #0006}
        .add{display:flex;flex-wrap:wrap;gap:10px;padding:16px}
        .add input{flex:1;min-width:200px}
        input,select,button{font:inherit;padding:9px 12px;border:1px solid #b7c8cb;border-radius:8px}
        button{background:#14525c;color:#fff;border:0;box-shadow:0 4px 0 #0a2d33;cursor:pointer}
        button:active{transform:translateY(4px);box-shadow:none}
        nav{display:grid;grid-template-columns:repeat(4,1fr);gap:12px;margin:28px 0}
        .tile{padding:12px;text-decoration:none;color:inherit;text-align:center;transition:transform .2s}
        .tile b{display:block;font-size:1.8rem}
        .tile:hover,.tile.on{transform:translateY(-6px)}
        .tile.on{background:#ffe08a}
        .grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(260px,1fr));gap:26px;perspective:900px}
        .ticket{padding:16px;border-top:8px solid var(--p);transition:transform .15s;transform-style:preserve-3d}
        .ticket h2{font-size:1.1rem;margin:10px 0;overflow-wrap:anywhere;transform:translateZ(30px)}
        .stamp{display:inline-block;color:var(--p);border:2px solid var(--p);border-radius:6px;padding:2px 8px;font-weight:700}
        .ticket small{float:right;color:#5b7176}
        .ticket form{display:flex;gap:8px;border-top:2px dashed #c9d6d8;padding-top:12px}
        .ticket select{flex:1}
        .High{--p:#c92a45}.Medium{--p:#a86f00}.Low{--p:#23835a}
        .empty{color:#fff}
        @media(max-width:520px){nav{grid-template-columns:repeat(2,1fr)}}
        @media(prefers-reduced-motion:reduce){*{transition:none!important}}
        </style>
        """;

    // tilt a ticket toward the mouse (desktop only)
    static final String SCRIPT = """
        <script>
        if (matchMedia('(hover:hover) and (prefers-reduced-motion:no-preference)').matches)
          document.querySelectorAll('.ticket').forEach(t => {
            t.onpointermove = e => {
              const r = t.getBoundingClientRect();
              const x = (e.clientX - r.left) / r.width - .5, y = (e.clientY - r.top) / r.height - .5;
              t.style.transform = `rotateY(${x * 12}deg) rotateX(${-y * 12}deg) translateY(-6px)`;
            };
            t.onpointerleave = () => t.style.transform = '';
          });
        </script>
        """;

    static String tile(String label, int count, boolean on) {
        String link = label.equals("All") ? "/" : "/?status=" + label.replace(" ", "+");
        return "<a class='tile" + (on ? " on" : "") + "' href='" + link + "'><b>" + count + "</b>" + label + "</a>";
    }

    static String page(String query) throws SQLException {
        String filter = query != null && query.startsWith("status=") ? query.substring(7).replace("+", " ") : "";
        StringBuilder h = new StringBuilder("<!doctype html><meta charset=utf-8>"
          + "<meta name=viewport content='width=device-width,initial-scale=1'><title>Helpdesk Tracker</title>" + STYLE
          + "<main><h1>Helpdesk Ticket Tracker</h1><form class=add method=post action=/add>"
          + "<input name=title placeholder='Describe the issue' maxlength=100 required>"
          + "<select name=priority>" + options(PRIORITIES, "Medium") + "</select><button>Add ticket</button></form><nav>");
        try (Connection c = DriverManager.getConnection(DB)) {
            Map<String, Integer> counts = new HashMap<>();
            try (ResultSet r = c.createStatement().executeQuery("SELECT status, COUNT(*) FROM tickets GROUP BY status")) {
                while (r.next()) counts.put(r.getString(1), r.getInt(2));
            }
            h.append(tile("All", counts.values().stream().mapToInt(Integer::intValue).sum(), filter.isEmpty()));
            for (String s : STATUSES) h.append(tile(s, counts.getOrDefault(s, 0), s.equals(filter)));
            h.append("</nav><div class=grid>");
            PreparedStatement p = c.prepareStatement("SELECT * FROM tickets WHERE ? = '' OR status = ? "
              + "ORDER BY CASE priority WHEN 'High' THEN 1 WHEN 'Medium' THEN 2 ELSE 3 END, id DESC");
            p.setString(1, filter);
            p.setString(2, filter);
            boolean any = false;
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    any = true;
                    int id = r.getInt("id");
                    String priority = r.getString("priority");
                    h.append("<article class='ticket ").append(priority).append("'><span class=stamp>").append(priority)
                     .append("</span><small>#").append(id).append("</small><h2>").append(esc(r.getString("title")))
                     .append("</h2><form method=post action=/status><input type=hidden name=id value=").append(id)
                     .append("><select name=status>").append(options(STATUSES, r.getString("status")))
                     .append("</select><button>Save</button></form></article>");
                }
            }
            if (!any) h.append("<p class=empty>No tickets here yet. Add one using the box at the top.</p>");
        }
        return h.append("</div></main>").append(SCRIPT).toString();
    }
}
