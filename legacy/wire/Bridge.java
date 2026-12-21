package test;

import java.io.*;
import java.net.*;
import java.util.UUID;
import net.minecraft.SharedConstants;
import org.bukkit.Bukkit;

/** Test-only barriers for two copies of the same inventory script. No item or packet data crosses here. */
final class Bridge {
    final boolean server;
    private final DataInputStream in;
    private final DataOutputStream out;
    private int sequence;
    private int expectedProtocol;
    private UUID run;

    private Bridge(Socket socket, boolean server) throws IOException {
        this.server = server;
        socket.setSoTimeout(30000);
        socket.setTcpNoDelay(true);
        in = new DataInputStream(socket.getInputStream());
        out = new DataOutputStream(socket.getOutputStream());
    }

    // Each native client has its own ordered control socket. The game connections carry every item.
    static void load(WirePlugin plugin, org.bukkit.inventory.ItemStack template, boolean active,
                     net.minecraft.core.RegistryAccess registry, String role) throws Exception {
        boolean server = role.equals("server");
        var loopback = InetAddress.getByName("127.0.0.1");
        int port = Integer.getInteger("sft.barrierPort", 25697);
        int target = Bukkit.getPort();
        int protocol = SharedConstants.getProtocolVersion();
        UUID session = UUID.randomUUID();
        var sockets = new Socket[Group.CLIENTS];
        var controls = new Bridge[sockets.length];
        try {
            try (var listener = server ? new ServerSocket(port, sockets.length, loopback) : null) {
                if (server) {
                    listener.setSoTimeout(120000);
                    plugin.getLogger().info("SPLIT READY");
                }
                for (int i = 0; i < sockets.length; i++) {
                    sockets[i] = server ? listener.accept() : new Socket(loopback, port);
                    var b = controls[i] = new Bridge(sockets[i], server);
                    b.out.writeInt(i);
                    b.out.writeInt(protocol);
                    b.out.writeInt(Group.ROUNDS);
                    if (b.in.readInt() != i || b.in.readInt() != protocol || b.in.readInt() != Group.ROUNDS)
                        throw new IOException("Mismatched load client, protocol or rounds");
                    if (server) {
                        b.out.writeUTF(session.toString());
                        b.out.writeInt(target);
                        b.out.writeBoolean(active);
                    } else {
                        UUID id = UUID.fromString(b.in.readUTF());
                        int backend = b.in.readInt();
                        boolean enabled = b.in.readBoolean();
                        if (backend == Bukkit.getPort() || (i > 0 && (!session.equals(id)
                                || target != backend || active != enabled))) throw new IOException("Mixed load sessions");
                        session = id;
                        target = backend;
                        active = enabled;
                    }
                }
            }
            new Group(plugin, template, active).run(target, registry, controls);
            plugin.getLogger().info("SPLIT PASS role=" + role + " run=" + session + " protocol=" + protocol
                    + " translation=" + active + " rounds=" + Group.ROUNDS);
        } finally {
            for (var socket : sockets) if (socket != null) socket.close();
        }
    }

    boolean won(boolean serverResult) throws IOException {
        if (!server) return in.readBoolean();
        out.writeBoolean(serverResult);
        return serverResult;
    }

    static void run(Wire wire, net.minecraft.core.RegistryAccess registry, String role) throws Exception {
        if (Boolean.getBoolean("sft.storage") || Boolean.getBoolean("sft.cargo") || Boolean.getBoolean("sft.group"))
            throw new IllegalStateException("Bridge requires the single inventory suite");
        var loopback = InetAddress.getByName("127.0.0.1");
        var port = Integer.getInteger("sft.barrierPort", 25697);
        if (role.equals("server")) {
            var via = Bukkit.getPluginManager().getPlugin("ViaVersion");
            if (via == null || !via.isEnabled()) throw new IllegalStateException("ViaVersion required");
            try (var listener = new ServerSocket(port, 1, loopback)) {
                listener.setSoTimeout(100000);
                wire.getLogger().info("BRIDGE READY");
                try (var peer = listener.accept()) {
                    var b = new Bridge(peer, true);
                    wire.bridge = b;
                    b.run = UUID.randomUUID();
                    b.out.writeLong(b.run.getMostSignificantBits());
                    b.out.writeLong(b.run.getLeastSignificantBits());
                    b.out.writeInt(Bukkit.getPort());
                    b.out.writeBoolean(wire.active);
                    b.out.writeBoolean(Boolean.getBoolean("sft.resume"));
                    int protocol = b.in.readInt();
                    if (protocol <= SharedConstants.getProtocolVersion())
                        throw new IOException("Expected a newer client");
                    b.expectedProtocol = protocol;
                    wire.serve();
                }
            }
        } else if (role.equals("client")) {
            if (wire.active) throw new IllegalStateException("Client fixture must not run Translation");
            try (var peer = new Socket(loopback, port)) {
                var b = new Bridge(peer, false);
                wire.bridge = b;
                b.run = new UUID(b.in.readLong(), b.in.readLong());
                int target = b.in.readInt();
                wire.active = b.in.readBoolean();
                if (b.in.readBoolean() != Boolean.getBoolean("sft.resume"))
                    throw new IOException("Resume flags differ");
                b.out.writeInt(SharedConstants.getProtocolVersion());
                wire.connect(target, registry, null, -1);
            }
        } else throw new IllegalArgumentException("Unknown bridge role");
    }

    void verifyProtocol(Wire wire) throws Exception {
        // The backend must independently confirm ViaVersion really handled this player.
        var loader = Bukkit.getPluginManager().getPlugin("ViaVersion").getClass().getClassLoader();
        var api = loader.loadClass("com.viaversion.viaversion.api.Via").getMethod("getAPI").invoke(null);
        var type = loader.loadClass("com.viaversion.viaversion.api.ViaAPI");
        int protocol = (int) type.getMethod("getPlayerVersion", UUID.class).invoke(api, wire.player.getUniqueId());
        if (protocol != expectedProtocol) throw new IOException("Wrong ViaVersion protocol " + protocol);
        wire.getLogger().info("BRIDGE VERIFIED run=" + run + " protocol=" + protocol
                + " target=" + SharedConstants.getProtocolVersion());
    }

    UUID runId() { return run; }

    // The client requests the next scheduled server assertion and waits for it to finish.
    void before() throws IOException {
        ++sequence;
        if (server) {
            if (in.readInt() != sequence) throw new IOException("Server script out of step");
        } else {
            out.writeInt(sequence);
            if (in.readInt() != sequence) throw new IOException("Client script out of step");
        }
    }

    void after() throws IOException {
        out.writeInt(sequence);
    }

    void finish() throws IOException {
        before();
        if (server) after();
    }
}
