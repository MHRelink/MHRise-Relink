-- Run after importing MHR Overlay so its OTF is available in an enabled MOD.
local font = assert(imgui.load_font("NotoSansSC-Bold.otf", 19, {0x0020, 0x00ff, 0}))
local d2d_font

re.on_draw_ui(function()
    imgui.push_font(font)
    imgui.text("MHR Overlay 字体加载通过")
    imgui.pop_font()
    d2d_font = d2d_font or assert(d2d.Font.new("NotoSansSC-Bold.otf", "NotoSansSC", 19, true, false))
    local width, height = d2d_font:measure("Overlay 字体")
    assert(width > 0 and height > 0, "D2D MOD font must load and measure")
end)

log.info("imgui MOD font: OTF handle and push/pop passed")
