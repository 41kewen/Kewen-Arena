package moe.kewen.armory;

/** GUI-scaled pixels. Rendering and hit tests use exactly the same geometry. */
record PanelLayout(int x,int y,int w,int h,int left,int gunH,int partH,int rowH,int rows) {
    // Match by the actual TaCZ attachment type; do not maintain a second order of translated labels.
    static String partName(int index) {
        return switch (moe.kewen.protocol.Wire.SLOTS.get(index)) {
            case "SCOPE" -> "瞄具";
            case "MUZZLE" -> "枪口";
            case "GRIP" -> "握把";
            case "STOCK" -> "枪托";
            case "LASER" -> "激光";
            default -> throw new IllegalArgumentException("未知配件类型");
        };
    }
    static PanelLayout of(int width,int height) {
        int w=Math.min(542,width-12), h=Math.min(350,height-12);
        int left=Math.max(108,Math.min(192,w*37/100));
        int available=h-56;
        int gunH=Math.max(20,(available-14)*48/300);
        int partH=Math.max(12,(available-14-3*gunH)/5);
        int rowH=available>=215?29:24;
        int rows=Math.max(2,(available-43)/rowH);
        return new PanelLayout((width-w)/2,(height-h)/2,w,h,left,gunH,partH,rowH,rows);
    }
    int body() { return y+28; }
    int foot() { return y+h-26; }
    int gunY(int index) { return body()+index*gunH; }
    int partY(int index) { return gunY(3)+14+index*partH; }
    int browserX() { return x+left+11; }
    int browserW() { return x+w-7-browserX(); }
    int searchW() { return browserW()-59; }
    int rowY(int index) { return body()+23+index*rowH; }
    int nav() { return foot()-18; }
    int saveX() { return x+w-79; }
    int cancelX() { return saveX()-48; }
}
