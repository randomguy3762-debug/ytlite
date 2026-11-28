package ytlite;

import org.schabi.newpipe.extractor.MediaFormat;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.localization.Localization;
import org.schabi.newpipe.extractor.search.SearchInfo;
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.schabi.newpipe.extractor.stream.StreamInfo;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.extractor.stream.VideoStream;
import org.schabi.newpipe.extractor.InfoItem;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Properties;

public class Main {
    static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0";
    static final Path DIR = Paths.get(
            System.getenv("APPDATA") != null ? System.getenv("APPDATA") : System.getProperty("user.home"), "ytlite");
    static final Path HIST = DIR.resolve("history.txt");
    static final Path CONF = DIR.resolve("settings.properties");
    static final Properties props = new Properties();

    static class Item {
        String url, title, by;
        long dur;
        @Override public String toString() {
            return title + "   -   " + by + (dur > 0 ? "   [" + fmt(dur) + "]" : "");
        }
    }

    static String fmt(long s) {
        long h = s / 3600, m = (s % 3600) / 60, x = s % 60;
        return (h > 0 ? h + ":" + String.format("%02d", m) : String.valueOf(m)) + ":" + String.format("%02d", x);
    }

    static JFrame frame;
    static JLabel status = new JLabel(" ");
    static JComboBox<String> qual;
    static DefaultListModel<Item> model = new DefaultListModel<>();
    static JList<Item> list = new JList<>(model);

    public static void main(String[] args) {
        try {
            Files.createDirectories(DIR);
            if (Files.exists(CONF)) try (InputStream in = Files.newInputStream(CONF)) { props.load(in); }
        } catch (IOException ignored) { }
        SwingUtilities.invokeLater(Main::ui);
    }

    static void saveProps() {
        try (OutputStream o = Files.newOutputStream(CONF)) { props.store(o, "ytlite"); } catch (IOException ignored) { }
    }

    static void ui() {
        try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); } catch (Exception ignored) { }
        frame = new JFrame("YTLite");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setSize(760, 520);
        frame.setLocationRelativeTo(null);

        JTextField q = new JTextField();
        JButton go = new JButton("Search");
        JButton hist = new JButton("History");
        JButton play = new JButton("Play");
        JButton set = new JButton("Player...");
        qual = new JComboBox<>(new String[]{"240", "360", "480", "720", "1080"});
        qual.setSelectedItem(props.getProperty("q", "480"));
        qual.addActionListener(e -> { props.setProperty("q", (String) qual.getSelectedItem()); saveProps(); });

        JPanel top = new JPanel(new BorderLayout(6, 6));
        top.add(q, BorderLayout.CENTER);
        top.add(go, BorderLayout.EAST);
        top.setBorder(BorderFactory.createEmptyBorder(8, 8, 4, 8));

        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 6));
        bottom.add(play); bottom.add(hist); bottom.add(new JLabel("Max quality:")); bottom.add(qual); bottom.add(set);
        JPanel south = new JPanel(new BorderLayout());
        south.add(bottom, BorderLayout.CENTER);
        south.add(status, BorderLayout.SOUTH);
        status.setBorder(BorderFactory.createEmptyBorder(0, 8, 6, 8));

        frame.add(top, BorderLayout.NORTH);
        frame.add(new JScrollPane(list), BorderLayout.CENTER);
        frame.add(south, BorderLayout.SOUTH);

        go.addActionListener(e -> search(q.getText().trim()));
        q.addActionListener(e -> search(q.getText().trim()));
        hist.addActionListener(e -> showHistory());
        play.addActionListener(e -> play(list.getSelectedValue()));
        set.addActionListener(e -> choosePlayer());
        list.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) play(list.getSelectedValue());
            }
        });

        frame.setVisible(true);
        showHistory();
    }

    static void setStatus(String s) { status.setText(s); }

    static synchronized void initNP() {
        if (NewPipe.getDownloader() == null) NewPipe.init(new Dl(), new Localization("en", "US"));
    }

    static void search(String query) {
        if (query.isEmpty()) return;
        setStatus("Searching...");
        new SwingWorker<List<Item>, Void>() {
            @Override protected List<Item> doInBackground() throws Exception {
                initNP();
                StreamingService yt = ServiceList.YouTube;
                SearchInfo info = SearchInfo.getInfo(yt,
                        yt.getSearchQHFactory().fromQuery(query, Collections.singletonList(YoutubeSearchQueryHandlerFactory.VIDEOS), ""));
                List<Item> out = new ArrayList<>();
                for (InfoItem i : info.getRelatedItems()) {
                    if (i instanceof StreamInfoItem) {
                        StreamInfoItem s = (StreamInfoItem) i;
                        Item it = new Item();
                        it.url = s.getUrl(); it.title = s.getName();
                        it.by = s.getUploaderName() == null ? "" : s.getUploaderName();
                        it.dur = s.getDuration();
                        out.add(it);
                    }
                }
                return out;
            }
            @Override protected void done() {
                try {
                    model.clear();
                    for (Item i : get()) model.addElement(i);
                    setStatus(model.size() + " results. Double-click to play.");
                } catch (Exception e) { setStatus("Error: " + cause(e)); }
            }
        }.execute();
    }

    static String cause(Exception e) {
        Throwable t = e;
        while (t.getCause() != null) t = t.getCause();
        return t.getMessage() == null ? t.toString() : t.getMessage();
    }

    // ---- history ----
    static void addHistory(Item it) {
        try {
            List<String> out = new ArrayList<>();
            out.add(String.join("\t", it.url, it.title.replace('\t', ' '), it.by.replace('\t', ' '), String.valueOf(it.dur)));
            if (Files.exists(HIST)) {
                for (String l : Files.readAllLines(HIST, StandardCharsets.UTF_8)) {
                    if (out.size() >= 100) break;
                    if (!l.startsWith(it.url + "\t")) out.add(l);
                }
            }
            Files.write(HIST, out, StandardCharsets.UTF_8);
        } catch (IOException ignored) { }
    }

    static void showHistory() {
        model.clear();
        try {
            if (Files.exists(HIST)) {
                for (String l : Files.readAllLines(HIST, StandardCharsets.UTF_8)) {
                    String[] p = l.split("\t");
                    if (p.length < 4) continue;
                    Item it = new Item();
                    it.url = p[0]; it.title = p[1]; it.by = p[2];
                    try { it.dur = Long.parseLong(p[3]); } catch (NumberFormatException ignored) { }
                    model.addElement(it);
                }
            }
        } catch (IOException ignored) { }
        setStatus("History (" + model.size() + ")");
    }

    // ---- player ----
    static File appDir() {
        try {
            return new File(Main.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getParentFile();
        } catch (Exception e) { return new File("."); }
    }

    static String findPlayer() {
        String saved = props.getProperty("player");
        if (saved != null && new File(saved).exists()) return saved;
        File d = appDir();
        String[] c = {
                new File(d, "mpv.exe").getPath(), new File(d, "mpv/mpv.exe").getPath(),
                "C:\\Program Files (x86)\\VideoLAN\\VLC\\vlc.exe", "C:\\Program Files\\VideoLAN\\VLC\\vlc.exe"
        };
        for (String s : c) if (new File(s).exists()) return s;
        return null;
    }

    static void choosePlayer() {
        JFileChooser fc = new JFileChooser();
        fc.setDialogTitle("Select vlc.exe or mpv.exe");
        if (fc.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
            props.setProperty("player", fc.getSelectedFile().getPath());
            saveProps();
            setStatus("Player set: " + fc.getSelectedFile().getName());
        }
    }

    static void play(Item it) {
        if (it == null) return;
        String player = findPlayer();
        if (player == null) {
            JOptionPane.showMessageDialog(frame,
                    "No video player found.\nInstall VLC 3.0.x (32-bit) or put mpv.exe next to the app,\nthen pick it in the next window.");
            choosePlayer();
            player = findPlayer();
            if (player == null) return;
        }
        final String pl = player;
        final int maxQ = Integer.parseInt((String) qual.getSelectedItem());
        setStatus("Loading stream...");
        new SwingWorker<String[], Void>() {
            @Override protected String[] doInBackground() throws Exception {
                initNP();
                StreamInfo si = StreamInfo.getInfo(ServiceList.YouTube, it.url);
                VideoStream vid = null;
                for (VideoStream v : si.getVideoOnlyStreams()) {
                    if (v.getHeight() > maxQ) continue;
                    boolean h264 = v.getFormat() == MediaFormat.MPEG_4 && v.getCodec() != null && v.getCodec().startsWith("avc1");
                    boolean better = vid == null || v.getHeight() > vid.getHeight();
                    if (h264 && better) vid = v;
                }
                AudioStream aud = null;
                for (AudioStream a : si.getAudioStreams()) {
                    boolean m4a = a.getFormat() == MediaFormat.M4A;
                    boolean curM4a = aud != null && aud.getFormat() == MediaFormat.M4A;
                    if (aud == null || (m4a && !curM4a) || (m4a == curM4a && a.getAverageBitrate() > aud.getAverageBitrate())) aud = a;
                }
                if (vid != null && aud != null) return new String[]{vid.getContent(), aud.getContent()};
                VideoStream prog = null;
                for (VideoStream v : si.getVideoStreams()) {
                    if (v.getHeight() <= maxQ && (prog == null || v.getHeight() > prog.getHeight())) prog = v;
                }
                if (prog == null && !si.getVideoStreams().isEmpty()) prog = si.getVideoStreams().get(0);
                if (prog == null) throw new Exception("No playable stream found");
                return new String[]{prog.getContent()};
            }
            @Override protected void done() {
                try {
                    String[] u = get();
                    List<String> cmd = new ArrayList<>();
                    cmd.add(pl);
                    cmd.add(u[0]);
                    if (new File(pl).getName().toLowerCase().contains("vlc")) {
                        if (u.length > 1) cmd.add("--input-slave=" + u[1]);
                        cmd.add("--http-user-agent=" + UA);
                        cmd.add("--meta-title=" + it.title);
                    } else {
                        if (u.length > 1) cmd.add("--audio-file=" + u[1]);
                        cmd.add("--user-agent=" + UA);
                        cmd.add("--ytdl=no");
                        cmd.add("--force-media-title=" + it.title);
                    }
                    new ProcessBuilder(cmd).start();
                    addHistory(it);
                    setStatus("Playing: " + it.title);
                } catch (Exception e) { setStatus("Error: " + cause(e)); }
            }
        }.execute();
    }
}
