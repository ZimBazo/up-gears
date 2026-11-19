package dev.upgears.arena.game;

public final class PlayerStats {
    private int kills;
    private int deaths;
    private int assists;

    public int kills() { return kills; }
    public int deaths() { return deaths; }
    public int assists() { return assists; }
    void addKill() { kills++; }
    void addDeath() { deaths++; }
    void addAssist() { assists++; }
    void reset() { kills = 0; deaths = 0; assists = 0; }
}
