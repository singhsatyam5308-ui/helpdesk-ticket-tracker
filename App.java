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

    static String page(String query) throws SQLException {
        String filter = query != null && query.startsWith("status=") ? query.substring(7).replace("+", " ") : "";
        StringBuilder h = new StringBuilder("<!doctype html><meta name=viewport content='width=device-width'><title>Helpdesk Tracker</title>"
          + "<style>body{font-family:sans-serif;max-width:760px;margin:auto;padding:16px}table{width:100%;border-collapse:collapse}"
          + "td,th{border-bottom:1px solid #ddd;padding:8px;text-align:left}input,select,button{padding:7px}form{display:inline}</style>"
          + "<h1>Helpdesk Ticket Tracker</h1><form method=post action=/add><input name=title placeholder='Describe the issue' maxlength=100 required> "
          + "<select name=priority>" + options(PRIORITIES, "Medium") + "</select> <button>Add ticket</button></form><p><a href=/>All</a>");
        try (Connection c = DriverManager.getConnection(DB)) {
            try (ResultSet r = c.createStatement().executeQuery("SELECT status, COUNT(*) FROM tickets GROUP BY status")) {
                while (r.next()) h.append(" | <a href='/?status=").append(r.getString(1).replace(" ", "+")).append("'>")
                    .append(r.getString(1)).append(": ").append(r.getInt(2)).append("</a>");
            }
            PreparedStatement p = c.prepareStatement("SELECT * FROM tickets WHERE ? = '' OR status = ? "
              + "ORDER BY CASE priority WHEN 'High' THEN 1 WHEN 'Medium' THEN 2 ELSE 3 END, id DESC");
            p.setString(1, filter);
            p.setString(2, filter);
            h.append("</p><table><tr><th>ID<th>Issue<th>Priority<th>Status</tr>");
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) h.append("<tr><td>").append(r.getInt("id")).append("<td>").append(esc(r.getString("title")))
                    .append("<td>").append(r.getString("priority")).append("<td><form method=post action=/status><input type=hidden name=id value=")
                    .append(r.getInt("id")).append("><select name=status>").append(options(STATUSES, r.getString("status")))
                    .append("</select> <button>Save</button></form></tr>");
            }
        }
        return h.append("</table>").toString();
    }
}
