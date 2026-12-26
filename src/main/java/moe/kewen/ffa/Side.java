package moe.kewen.ffa;

enum Side {
    FREE("spawn","出生点"), RED("red","红方出生点"), BLUE("blue","蓝方出生点");
    final String id,label;
    Side(String id,String label) { this.id=id;this.label=label; }
    String team() { return this == RED ? "红方" : this == BLUE ? "蓝方" : "自由"; }
    Mode mode() { return this == FREE ? Mode.FFA : Mode.TEAM; }
}
