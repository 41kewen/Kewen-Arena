package moe.kewen.ffa;

enum Mode {
    FFA("ffa","乱斗"), TEAM("tdm","团队竞技");
    final String id, label;
    Mode(String id,String label) { this.id=id;this.label=label; }
    static Mode parse(String input) {
        for (var mode:values()) if (mode.id.equals(input)) return mode;
        throw new IllegalArgumentException("模式须为 ffa 或 tdm");
    }
}
