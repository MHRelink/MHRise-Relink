package io.github.iamwilmar.mhriseport;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

public final class RiseActionBarsTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static Controls controls(Map<String, Object> values) throws Exception {
        Method factory = ControlsActionBarsTest.class.getDeclaredMethod("controls", Map.class);
        factory.setAccessible(true);
        return (Controls) factory.invoke(null, values);
    }

    private static final class Menu {
        final Controls cfg;
        Runnable action;
        Consumer<String> answer;
        String title, initial;
        int limit, changed, prompts;

        Menu(Controls cfg) { this.cfg = cfg; }

        @SuppressWarnings("unchecked")
        RiseOptionalModules.Menu ui() {
            return (RiseOptionalModules.Menu) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[] {RiseOptionalModules.Menu.class}, (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "tr": return args[1];
                            case "controls": return cfg;
                            case "action": title = (String) args[0]; action = (Runnable) args[2]; return null;
                            case "prompt":
                                check(args[0].equals(title), "prompt title matches the current-bar action");
                                initial = (String) args[2]; limit = (int) args[3]; answer = (Consumer<String>) args[4];
                                prompts++; return null;
                            case "changed": changed++; return null;
                            default: throw new AssertionError("unexpected menu dependency: " + method.getName());
                        }
                    });
        }

        void rename(String value) {
            action.run();
            check(limit == 24, "the shared prompt enforces the 24-character entry limit");
            answer.accept(value);
        }
    }

    public static void main(String[] args) throws Exception {
        Map<String, Object> values = new HashMap<>();
        Controls cfg = controls(values);
        RiseActionBars module = new RiseActionBars();
        RiseOptionalModules.Module absent = new RiseOptionalModules.Module() {};
        check(module.actionBarCount() == 21 && Controls.actionBarCount() == 21,
                "module enables one base bar and twenty custom bars");
        check(absent.actionBarCount() == 14, "the default provider retains the original fourteen visible bars");
        check(cfg.actionBarName.length == 21 && cfg.actionBarLayout.length == 21 && cfg.actionBarCombo.length == 21,
                "all twenty-one slots share the existing core storage");
        for (int i = 0; i < 21; i++) {
            String fallback = i == 0 ? "基础栏" : "自定义栏 " + i;
            check(module.actionBarLabel(cfg, i, fallback).equals(fallback), "unnamed slot retains default label");
            cfg.actionBarName[i] = "栏 " + i;
            check(module.actionBarLabel(cfg, i, fallback).equals("栏 " + i), "every slot can display its own name");
            check(absent.actionBarLabel(cfg, i, fallback).equals(fallback), "absent module preserves default labels");
        }
        cfg.actionBarName[20] = "";
        check(module.actionBarLabel(cfg, 20, "自定义栏 20").equals("自定义栏 20"), "empty stored name uses fallback");

        cfg.activeActionBar = 20;
        Menu menu = new Menu(cfg);
        module.actionBarSettings(menu.ui());
        check(menu.title.equals("重命名当前栏") && menu.action != null && menu.prompts == 0,
                "rename adds one action and opens the shared prompt only on click");
        menu.rename("  弓箭·蓄力★  ");
        check(menu.initial.equals("") && cfg.actionBarName[20].equals("弓箭·蓄力★"), "rename trims a Chinese or symbol name in the active slot");
        check(menu.changed == 1 && "弓箭·蓄力★".equals(values.get("action_bar_name_20")),
                "confirmed name is immediately saved through the existing controls preference writer");

        cfg.activeActionBar = 0;
        menu.action.run();
        check(menu.initial.equals("栏 0"), "base bar can be named and starts with its current name");
        cfg.activeActionBar = 6;
        menu.answer.accept("同名栏");
        check(cfg.actionBarName[0].equals("同名栏") && cfg.actionBarName[6].equals("栏 6"),
                "prompt captures its original slot when the active selection later changes");
        menu.rename("同名栏");
        check(cfg.actionBarName[0].equals("同名栏") && cfg.actionBarName[6].equals("同名栏")
                        && cfg.actionBarName[7].equals("栏 7"),
                "duplicate names identify separate slots and leave other bars unchanged");

        int changed = menu.changed;
        Map<String, Object> saved = new HashMap<>(values);
        menu.rename(null);
        check(menu.changed == changed && saved.equals(values) && cfg.actionBarName[6].equals("同名栏"),
                "cancel changes neither the slot nor saved preferences");
        menu.rename(" \t\r\n ");
        check(cfg.actionBarName[6] == null && !values.containsKey("action_bar_name_6")
                        && module.actionBarLabel(cfg, 6, "自定义栏 6").equals("自定义栏 6"),
                "blank input removes custom metadata and restores the default label");

        menu.rename("甲".repeat(24) + "乙");
        check(cfg.actionBarName[6].equals("甲".repeat(24)), "input is bounded even when bypassing the prompt filter");
        menu.rename("a".repeat(23) + "😀尾");
        check(cfg.actionBarName[6].equals("a".repeat(23)), "UTF-16 boundary never retains half a surrogate pair");
        menu.rename("a".repeat(22) + "😀尾");
        check(cfg.actionBarName[6].equals("a".repeat(22) + "😀"), "complete supplementary character fits at the boundary");
        menu.rename("甲\u0000乙\n丙\u007f丁");
        check(cfg.actionBarName[6].equals("甲乙丙丁"), "control characters are removed by the shared sanitizer");
        menu.rename("甲\u2028乙\u2029丙");
        check(cfg.actionBarName[6].equals("甲乙丙"), "Unicode line and paragraph separators cannot split labels");
        check(cfg.actionBarName[20].equals("弓箭·蓄力★"), "renaming another bar preserves extra-slot metadata");
        System.out.println("Action-bar count, naming and removal-default module tests passed.");
    }
}
