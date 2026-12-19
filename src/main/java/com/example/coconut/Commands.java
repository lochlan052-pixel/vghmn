package com.example.coconut;

import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.List;

/** Chat commands that start with a dot, e.g. .friend add Steve */
final class Commands {
    private Commands() {
    }

    static void init() {
        ClientSendMessageEvents.ALLOW_CHAT.register(message -> {
            if (!message.startsWith(".") || message.startsWith("..") || message.length() < 2) return true;
            try {
                handle(message.substring(1).trim());
            } catch (Exception e) {
                say("Error: " + e.getMessage());
            }
            return false;
        });
    }

    public static void say(String text) {
        Minecraft c = Minecraft.getInstance();
        if (c.player != null) c.player.displayClientMessage(Component.literal("[Coconut] " + text), false);
    }

    /** Sends the server's own /tp command. It only works where you have permission to use it. */
    private static void runTp(String target) {
        Minecraft c = Minecraft.getInstance();
        if (c.player == null || c.player.connection == null) return;
        c.player.connection.sendCommand("tp @s " + target);
        say("Sent /tp @s " + target + " (the server decides whether it is allowed)");
    }

    private static void handle(String line) {
        String[] a = line.split("\\s+");
        ModConfig cfg = CoconutClient.CONFIG;
        switch (a[0].toLowerCase()) {
            case "help" -> {
                say("Commands: .friend add|remove|list <name>   .wp add|remove|list <name>   .death   .back   .build   .tp <x y z|waypoint|player>");
                say(".macro <1-4> <text or /command>   .toggle <module>   .profile save|load <1-9>");
            }
            case "build" -> say(Bots.BuilderBot.command(a));
            case "chunks" -> {
                for (String line : ChunkFinder.summary(10)) say(line);
            }
            case "death" -> say(DeathPoint.describe());
            case "back" -> {
                ModConfig.Waypoint w = null;
                for (ModConfig.Waypoint x : cfg.waypoints) if (x.name.equals("Death")) w = x;
                if (w == null) say("No death point saved.");
                else runTp(w.x + " " + w.y + " " + w.z);
            }
            case "tp" -> {
                if (a.length == 4) runTp(a[1] + " " + a[2] + " " + a[3]);
                else if (a.length == 2) {
                    ModConfig.Waypoint w = null;
                    for (ModConfig.Waypoint x : cfg.waypoints) if (x.name.equalsIgnoreCase(a[1])) w = x;
                    if (w != null) runTp(w.x + " " + w.y + " " + w.z);
                    else runTp(a[1]);
                } else say("Usage: .tp <x> <y> <z>   .tp <waypoint>   .tp <player>   (needs operator permission on the server)");
            }
            case "friend", "friends" -> {
                if (a.length >= 3 && a[1].equalsIgnoreCase("add")) {
                    if (cfg.friends.stream().noneMatch(f -> f.equalsIgnoreCase(a[2]))) cfg.friends.add(a[2]);
                    cfg.save();
                    say("Added friend " + a[2]);
                } else if (a.length >= 3 && a[1].equalsIgnoreCase("remove")) {
                    cfg.friends.removeIf(f -> f.equalsIgnoreCase(a[2]));
                    cfg.save();
                    say("Removed friend " + a[2]);
                } else {
                    say("Friends: " + (cfg.friends.isEmpty() ? "(none)" : String.join(", ", cfg.friends)));
                }
            }
            case "wp", "waypoint" -> {
                Minecraft c = Minecraft.getInstance();
                if (a.length >= 2 && a[1].equalsIgnoreCase("add") && c.player != null && c.level != null) {
                    String name = a.length >= 3 ? a[2] : "WP" + (cfg.waypoints.size() + 1);
                    cfg.waypoints.add(new ModConfig.Waypoint(name, c.level.dimension().toString(),
                            (int) Math.floor(c.player.getX()), (int) Math.floor(c.player.getY()), (int) Math.floor(c.player.getZ())));
                    cfg.save();
                    say("Saved waypoint " + name);
                } else if (a.length >= 3 && a[1].equalsIgnoreCase("remove")) {
                    cfg.waypoints.removeIf(w -> w.name.equalsIgnoreCase(a[2]));
                    cfg.save();
                    say("Removed waypoint " + a[2]);
                } else {
                    List<ModConfig.Waypoint> l = cfg.waypoints;
                    if (l.isEmpty()) say("No waypoints.");
                    for (int i = 0; i < l.size(); i++) {
                        ModConfig.Waypoint w = l.get(i);
                        say((i + 1) + ". " + w.name + " " + w.x + ", " + w.y + ", " + w.z);
                    }
                }
            }
            case "macro" -> {
                int idx = Integer.parseInt(a[1]) - 1;
                String text = line.substring(line.indexOf(a[1]) + a[1].length()).trim();
                cfg.macros.set(idx, text);
                cfg.save();
                say("Macro " + a[1] + " = " + text);
            }
            case "toggle" -> {
                Feature f = Features.get(a[1].toLowerCase());
                if (f == null) {
                    say("No module called " + a[1]);
                } else {
                    f.toggle();
                    say(f.name + " " + (f.isEnabled() ? "ON" : "OFF"));
                }
            }
            case "profile" -> {
                int n = Integer.parseInt(a[2]);
                if (a[1].equalsIgnoreCase("save")) say(Features.saveProfile(n) ? "Saved profile " + n : "Could not save");
                else say(Features.loadProfile(n) ? "Loaded profile " + n : "Profile " + n + " not found");
            }
            default -> say("Unknown command. Try .help");
        }
    }
}
