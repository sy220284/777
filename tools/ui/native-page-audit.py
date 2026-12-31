#!/usr/bin/env python3
"""Capture native pixels only for observed, stable routes of the selected application."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import tempfile
import time
import uuid
import xml.etree.ElementTree as ET
from zipfile import ZipFile

from component_evidence import verify_png

ROOT = Path(__file__).resolve().parents[2]
STRINGS = {
    e.attrib['name']: ''.join(e.itertext())
    for path in (ROOT / 'app/src/main/res/values').glob('*.xml')
    for e in ET.parse(path).getroot() if e.tag == 'string'
}
PACKAGES = ('com.sy220284.dshmobile', 'com.sy220284.dshmobile.debug')
# First key: sidebar entry. Remaining keys: actual title and page-specific controls.
PUBLISHED_PAGES = {
    'workspace': ('chatlist_workspace_files', 'app_project_title', 'local_files_refresh', 'fluid_files_search'),
    'tasks-work': ('tasks_title', 'tasks_title', 'tasks_new'),
    'tools': ('tools_title', 'tools_title', 'tools_refresh', 'extension_discover'),
    'settings-root': ('settings_title', 'settings_title', 'settings_search_title', 'settings_page_models'),
    'personas': ('persona_gallery_title', 'persona_gallery_title', 'persona_gallery_add'),
    'diary': ('chat_diary_title', 'chat_diary_title', 'chat_diary_subtitle'),
}
# Candidate destinations may evolve without extending a reviewed release.
PAGES = {
    'workspace': ('chatlist_workspace_files', 'app_project_title', 'local_files_refresh',
                  'journey_workspace_search', 'local_workspace_tasks'),
    # These are live selectors, not empty-state copy or text from an archived plan.
    'tasks-work': (*PUBLISHED_PAGES['tasks-work'], 'tasks_board_pending', 'tasks_board_scheduled'),
    'tools': PUBLISHED_PAGES['tools'],
    'settings-root': PUBLISHED_PAGES['settings-root'],
}
WORKBENCH = ('drawer_workbench_home', 'chatlist_workspace_files', 'tasks_title', 'drawer_management')
MANAGEMENT = ('tools_title', 'settings_title')
RETIRED_ENTRIES = {'人物图集', '人物图库', '人设图集', '人物手记', '人物日记', '在人物图集中查看'}
DRAWER = ('chatlist_workspace_files', 'tasks_title', 'settings_title')
HOME = ('app_open_navigation', 'local_session_actions', 'local_team_mode_short')
DESCRIPTIONS = {'app_open_navigation', 'local_session_actions', 'common_back', 'local_files_refresh',
                'tasks_new', 'tools_refresh', 'settings_search_title'}


# The three published tags below share two independent drawers, not the current
# unified shell. Pin the reviewed source and APK together: a re-tagged build or
# an unknown version must not silently inherit either version's UI assumptions.
LEGACY_RELEASES = {
    'v0.12.0-777.422': ('b8e10e74d110f12c9c1ca70141325f7240b2527f',
                        '8c7fca1a83ca12704718602882e171c804da852debf21877e6c960a37545bff3'),
    'v0.12.0-777.423': ('4fa377a2890164c687b3319c78e2d17c5cb32a8e',
                        'c94b8ed642e1606ca300b3fb286f48e37317db35572956549f75e81d57fb47e3'),
    'v0.12.0-777.424': ('15437765368eecfbdbee7d9e372a74195efff0e4',
                        '9fbf392a26fafbbb52559cf75c00e0b0d84bcf554c58148a8f3f546bbd5c6f49'),
}
# 425 is the first single-drawer release. Identity and labels are from the
# signed APK, not the candidate checkout and not a range of future tags.
UNIFIED_RELEASES = {
    'v0.12.0-777.425': ('12b17b29d7c38265a1d7b22bb71dc16e5e2220ed',
                        'd7d5d8b1fc40b1df0c1f990402d19d98a15d49d6804e056b4394c6f76e658b5c'),
    'v0.12.0-777.426': ('459cefae19a4325a12046690dce47b7a37151f0b',
                        '3039d769bf89a735fb030a9f8424320098848f091a82f77937f6b8a54c613a7f'),
}
# .427 is the first signed four-entry workbench. Keep its observed selectors
# separate from the mutable development resources and from the old six pages.
WORKBENCH_RELEASES = {
    'v0.12.0-777.427': ('17626c171e8440e42b97f44f1de3f61425a08dff',
                        'e9621ce2fea6aae577c309fa29423a15401006b7d464dfb9bdcd4beac4ad2e44'),
}
WORKBENCH_STRINGS = {
    'common_back': '返回', 'shenyan_onboarding_skip': '跳过引导',
    'app_open_navigation': '打开侧栏', 'local_session_actions': '对话操作',
    'chat_composer_send': '发送消息', 'local_execution_options': '执行选项',
    'drawer_workbench_home': '会话首页', 'drawer_management': '管理',
    'chatlist_workspace_files': '项目与文件', 'app_project_title': '项目与文件',
    'local_files_refresh': '刷新', 'fluid_files_search': '搜索文件名或路径',
    'local_workspace_tasks': '任务文件', 'local_workspace_deliverables': '交付成果',
    'tasks_title': '任务与自动化', 'tasks_new': '新建自动化',
    'tasks_board_pending': '待处理', 'tasks_board_running': '运行中',
    'tasks_board_scheduled': '定时', 'tasks_board_history': '历史',
    'tools_title': '能力与连接', 'tools_refresh': '刷新能力状态', 'extension_discover': '发现',
    'settings_title': '设置', 'settings_search_title': '搜索设置', 'settings_page_models': 'API 模型配置',
}
WORKBENCH_PAGES = {
    'workspace': (*PUBLISHED_PAGES['workspace'], 'local_workspace_tasks', 'local_workspace_deliverables'),
    'tasks-work': (*PUBLISHED_PAGES['tasks-work'], 'tasks_board_pending', 'tasks_board_running',
                   'tasks_board_scheduled', 'tasks_board_history'),
    'tools': PUBLISHED_PAGES['tools'],
    'settings-root': PUBLISHED_PAGES['settings-root'],
}
# The signed .428 warm-paper workbench retains the four-entry journey, but
# its workspace uses the scoped search caption. Future candidate entry points
# must not change this snapshot or the first four-entry release's snapshot.
WARM_WORKBENCH_RELEASES = {
    'v0.12.0-777.428': ('f2b89a3fb3eb960304ed00f111ff7977b1728fc3',
                        '62571d73c11add64bfe19026c0c7383e2271f061cb8ea8119d8877dd42761ff0'),
}
WARM_WORKBENCH_STRINGS = {
    **{key: text for key, text in WORKBENCH_STRINGS.items() if key != 'fluid_files_search'},
    'journey_workspace_search': '整个工作区 · 文件名或路径',
}
WARM_WORKBENCH_PAGES = {
    **WORKBENCH_PAGES,
    'workspace': ('chatlist_workspace_files', 'app_project_title', 'local_files_refresh',
                  'journey_workspace_search', 'local_workspace_tasks', 'local_workspace_deliverables'),
}
UNIFIED_STRINGS = {
    'common_back': '返回', 'shenyan_onboarding_skip': '跳过引导',
    'app_open_navigation': '打开侧栏', 'local_session_actions': '对话操作', 'local_team_mode_short': '团队',
    'chatlist_workspace_files': '工作区文件', 'app_project_title': '工作区文件',
    'local_files_refresh': '刷新', 'fluid_files_search': '搜索文件名或路径',
    'tasks_title': '定时任务', 'tasks_new': '新建自动化',
    'tools_title': '能力中心', 'tools_refresh': '刷新能力状态', 'extension_discover': '发现',
    'settings_title': '设置', 'settings_search_title': '搜索设置', 'settings_page_models': '模型与账户',
    'persona_gallery_title': '人设图集', 'persona_gallery_add': '添加人物',
    'chat_diary_title': '人物手记', 'chat_diary_subtitle': '写给自己的一点心里话',
}
LEGACY_STRINGS = {
    **UNIFIED_STRINGS,
    'shenyan_onboarding_skip': '我之前用过', 'chatlist_new_session': '新建会话',
    'local_chat_no_persona': '未选择角色', 'local_chat_composer_no_persona_hint': '发送消息…',
    'local_usage_chat': '聊天', 'local_usage_work': '工作', 'local_group_chat_title': '群聊',
    'tasks_chat_title': '定时互动', 'tasks_chat_events': '事件',
}
LEGACY_GROUPS = {
    'work': ('workspace', 'tasks-work', 'tools', 'settings-root'),
    'chat': ('personas', 'diary', 'tasks-chat'),
}
LEGACY_PAGES = {
    **PUBLISHED_PAGES,
    'tasks-chat': ('tasks_chat_title', 'tasks_chat_title', 'tasks_chat_events'),
}


def bounds(node):
    match = re.fullmatch(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]', node.get('bounds', ''))
    if not match or node.get('visible-to-user') == 'false':
        return None
    x1, y1, x2, y2 = map(int, match.groups())
    if x2 > x1 and y2 > y1:
        return x1, y1, x2, y2


def visible(tree, package):
    roots = tree.findall('node')
    if tree.tag != 'hierarchy' or not roots or any(node.get('package') != package for node in roots):
        raise RuntimeError('Foreground window is not owned by the requested package')
    nodes = [n for n in tree.iter('node') if bounds(n)]
    if any(n.get('package') not in (None, '', package) for n in nodes):
        raise RuntimeError('Foreign window visible over the application')
    return [n for n in nodes if n.get('package') == package]


def candidates(nodes, key, strings=STRINGS):
    fields = ('content-desc',) if key in DESCRIPTIONS else ('text', 'content-desc')
    return {bounds(n) for n in nodes if n.get('enabled') != 'false'
            and any(n.get(field) == strings[key] for field in fields)}


def identify(tree, package, *, strings=STRINGS, pages=PAGES, workbench=True):
    nodes = visible(tree, package)
    def has(key):
        return bool(candidates(nodes, key, strings))
    if has('shenyan_onboarding_skip'):
        return 'intro' if not has('app_open_navigation') else None
    # A sheet still sliding out can show a page heading *and* adjacent drawer entries.
    adjacent = sum(has(spec[0]) for spec in pages.values()) >= 2
    if workbench:
        # A focusable menu may be reported as a separate window or over the drawer.
        if adjacent or has('drawer_management') or has('drawer_workbench_home'):
            if has('common_back'):
                return None
            # A disabled entry is still a visible entry. Check merged labels too.
            if any(line.strip() in RETIRED_ENTRIES for n in nodes for field in ('text', 'content-desc')
                   for line in n.get(field, '').splitlines()):
                raise RuntimeError('Retired library entry visible in workbench navigation')
            if all(map(has, MANAGEMENT)):
                return 'management'
            if any(map(has, MANAGEMENT)):
                return None
            return 'sidebar' if all(map(has, WORKBENCH)) else None
    elif adjacent:
        return 'sidebar' if all(map(has, DRAWER)) and not has('common_back') else None
    if has('app_open_navigation'):
        editor = any(n.get('class') == 'android.widget.EditText' and n.get('enabled') == 'true'
                     for n in nodes)
        if workbench:
            # A new draft can have disabled controls, but both real icons must be
            # visible to accessibility. A message containing either label is not an action.
            controls = ('chat_composer_send', 'local_execution_options')
            actions = all(any(n.get('content-desc') == strings[key] for n in nodes)
                          for key in controls)
            return 'home' if (editor and has('local_session_actions') and actions
                              and not has('common_back')) else None
        return 'home' if editor and all(map(has, HOME)) and not has('common_back') else None
    if not has('common_back'):
        return None
    matches = [page for page, spec in pages.items() if all(map(has, spec[1:]))]
    return matches[0] if len(matches) == 1 else None


def contour(tree, package):
    keys = ('class', 'resource-id', 'text', 'content-desc', 'bounds', 'selected', 'enabled', 'checked',
            'focused', 'clickable', 'scrollable')
    return tuple(tuple(n.get(k) for k in keys) for n in visible(tree, package))


class Tour:
    strings = STRINGS
    pages = PAGES
    workbench = True

    def route(self, tree):
        return identify(tree, self.package, strings=self.strings, pages=self.pages, workbench=self.workbench)

    def __init__(self, package, out):
        self.package = package
        self.out = out
        self.visited = {}
        self.last = None
        self.adb_prefix = ['adb']

    def adb(self, *args, timeout=60):
        result = subprocess.run([*self.adb_prefix, *args], capture_output=True, timeout=timeout)
        if result.returncode:
            raise RuntimeError(f'adb {args}: {result.stdout!r} {result.stderr!r}')
        return result.stdout

    def tree(self):
        # A failed dump must never read a previous successful page.
        path = f'/sdcard/ui-audit-{uuid.uuid4().hex}.xml'
        for attempt in range(10):
            try:
                self.adb('shell', '-n', 'uiautomator', 'dump', path)
                tree = ET.fromstring(self.adb('exec-out', 'cat', path))
                if tree.tag != 'hierarchy' or not tree.findall('node'):
                    raise RuntimeError('Empty Android hierarchy')
                break
            except (ET.ParseError, RuntimeError):
                if attempt == 9:
                    raise
                time.sleep(.4)
            finally:
                self.adb('shell', '-n', 'rm', '-f', path)
        visible(tree, self.package)  # Reject launcher/system/foreign roots. Do not relaunch.
        self.last = tree
        return tree

    def wait(self, *routes, timeout=20, accept=None):
        deadline = time.monotonic() + timeout
        previous = None
        while time.monotonic() < deadline:
            tree = self.tree()
            route = self.route(tree)
            ready = route in routes and (accept is None or accept(tree))
            current = (route, contour(tree, self.package)) if ready else None
            if current is not None and previous == current:
                return tree
            previous = current
            time.sleep(.25)
        raise RuntimeError(f'No stable application route: {routes}')

    def capture(self, name, route, accept=None):
        tree = self.wait(route, accept=accept)
        pixels = self.adb('exec-out', 'screencap', '-p')
        verify_png(pixels)
        after = self.tree()
        if (self.route(after) != route or (accept is not None and not accept(after))
                or contour(after, self.package) != contour(tree, self.package)):
            raise RuntimeError(f'Route changed while capturing {name}')
        ET.ElementTree(after).write(self.out / (name + '.xml'), encoding='utf-8')
        (self.out / (name + '.png')).write_bytes(pixels)
        self.visited[name] = {'observed': route, 'png_sha256': hashlib.sha256(pixels).hexdigest()}
        return after

    def tap(self, tree, key, route):
        for swipe in range(7):
            if self.route(tree) != route:
                raise RuntimeError(f'Lost source route for {key}')
            nodes = visible(tree, self.package)
            matches = candidates(nodes, key, self.strings)
            if len(matches) == 1:
                x1, y1, x2, y2 = matches.pop()
                self.adb('shell', '-n', 'input', 'tap', str((x1+x2)//2), str((y1+y2)//2))
                return
            if matches:
                raise RuntimeError(f'Ambiguous navigation control: {key}')
            scrollers = [bounds(n) for n in nodes if n.get('scrollable') == 'true']
            if route != 'sidebar' or not scrollers or swipe == 6:
                break
            x1, y1, x2, y2 = max(scrollers, key=lambda b: (b[2]-b[0])*(b[3]-b[1]))
            x = str((x1+x2)//2)
            self.adb('shell', '-n', 'input', 'swipe', x, str(y2-24), x, str(y1+24), '350')
            tree = self.wait('sidebar')
        raise RuntimeError(f'Missing navigation control: {key}')

    def back_home(self, *, from_page=False):
        self.adb('shell', '-n', 'input', 'keyevent', '4')
        if from_page:
            # localFeatureBack reopens the drawer on compact layouts. Only a
            # positively identified, stable drawer permits the second Back.
            tree = self.wait('home', 'sidebar')
            if self.route(tree) == 'home':
                return tree
            self.adb('shell', '-n', 'input', 'keyevent', '4')
        return self.wait('home')

    def launch(self):
        self.adb('shell', '-n', 'am', 'start', '-W', '--user', self.user, '-n', self.component,
                 '-a', 'android.intent.action.MAIN', '-c', 'android.intent.category.LAUNCHER')

    def installed_path(self, digest):
        output = self.adb('shell', '-n', 'pm', 'path', '--user', self.user, self.package).decode().strip()
        match = re.fullmatch(r'package:(/data/app/[\w.~+=/-]+/base\.apk)', output)
        if not match:
            raise RuntimeError('Expected one installed base APK')
        path = match.group(1)
        measured = self.adb('shell', '-n', 'sha256sum', path).decode().split()
        if measured != [digest, path]:
            raise RuntimeError('Installed APK differs from the supplied artifact')
        return path

    def install(self, apk, digest):
        self.adb('install', '--no-streaming', '-r', str(apk), timeout=180)
        package = self.adb('shell', '-n', 'dumpsys', 'package', self.package).decode()
        version = re.search(r'versionName=(\S+)', package)
        if not version:
            raise RuntimeError('Installed package version could not be verified')
        self.user = self.adb('shell', '-n', 'am', 'get-current-user').decode().strip()
        path = self.installed_path(digest)
        self.adb('shell', '-n', 'pm', 'grant', self.package, 'android.permission.POST_NOTIFICATIONS')
        resolved = self.adb('shell', '-n', 'cmd', 'package', 'resolve-activity', '--brief', '--query-flags',
                            '0', '--user', self.user, '-a', 'android.intent.action.MAIN',
                            '-c', 'android.intent.category.LAUNCHER', '-p', self.package).decode().strip()
        (self.out/'package-state.txt').write_text(package)
        (self.out/'launcher-resolution.txt').write_text(resolved)
        self.component = resolved.splitlines()[-1] if resolved else ''
        if not self.component.startswith(self.package + '/'):
            raise RuntimeError('Wrong launcher: ' + resolved)
        return {'package': self.package, 'version': version.group(1), 'installed_path': path,
                'api': self.adb('shell', '-n', 'getprop', 'ro.build.version.sdk').decode().strip(),
                'abis': self.adb('shell', '-n', 'getprop', 'ro.product.cpu.abilist').decode().strip()}

    def start(self):
        self.launch()
        tree = self.wait('intro', 'home', timeout=60)
        if self.route(tree) == 'intro':
            self.capture('first-launch-0', 'intro')
            # Re-read the button rather than tapping coordinates from the screenshot.
            current = self.tree()
            if self.route(current) == 'intro':
                self.tap(current, 'shenyan_onboarding_skip', 'intro')
        return self.capture('home-initial', 'home')

    def visit(self, home, route, entry):
        self.tap(home, 'app_open_navigation', 'home')
        self.tap(self.wait('sidebar'), entry, 'sidebar')
        self.capture(route, route)
        home = self.back_home(from_page=True)
        self.visited[route]['returned_to'] = 'home'
        return home

    def walk(self):
        home = self.start()
        self.tap(home, 'app_open_navigation', 'home')
        self.capture('sidebar-work', 'sidebar')
        self.back_home()
        home = self.capture('home-work', 'home')
        for route, (entry, *_) in self.pages.items():
            home = self.visit(home, route, entry)
        self.adb('shell', '-n', 'am', 'force-stop', self.package)
        expected = {'home-initial': 'home', 'sidebar-work': 'sidebar', 'home-work': 'home',
                    **{route: route for route in self.pages}}
        if any(self.visited.get(name, {}).get('observed') != route for name, route in expected.items()):
            raise RuntimeError('Incomplete native tour')


class WorkbenchTour(Tour):
    # Compact phone: dismissing Management must leave the drawer, not exit the app.
    def start(self):
        home = super().start()
        self.tap(home, 'app_open_navigation', 'home')
        self.tap(self.wait('sidebar'), 'drawer_management', 'sidebar')
        self.capture('management', 'management')
        self.adb('shell', '-n', 'input', 'keyevent', '4')
        drawer = self.wait('sidebar')
        self.visited['management']['returned_to'] = 'sidebar'
        self.tap(drawer, 'drawer_workbench_home', 'sidebar')
        home = self.wait('home')
        self.visited['management']['home_entry'] = 'home'
        return home

    def visit(self, home, route, entry):
        self.tap(home, 'app_open_navigation', 'home')
        drawer = self.wait('sidebar')
        source = 'sidebar'
        if entry in MANAGEMENT:
            self.tap(drawer, 'drawer_management', 'sidebar')
            source = 'management'
            drawer = self.wait(source)
        self.tap(drawer, entry, source)
        self.capture(route, route)
        self.adb('shell', '-n', 'input', 'keyevent', '4')
        self.wait('sidebar')
        home = self.back_home()
        self.visited[route].update(entered_via=source, returned_via='sidebar', returned_to='home')
        return home


TRAIL_ANCHORS = {'home': 'trail-anchor-conversation', 'workspace': 'trail-anchor-projects',
                 'tasks-work': 'trail-anchor-tasks'}


class TrailTour(Tour):
    """Check the current primary navigation without changing any signed release contract."""

    def tagged(self, nodes, tag, *, action=False):
        aliases = {tag, self.package + ':id/' + tag}
        return [n for n in nodes if n.get('resource-id') in aliases and n.get('enabled') != 'false'
                and (not action or n.get('clickable') == 'true')]

    def route(self, tree):
        nodes = visible(tree, self.package)

        def has(key):
            return bool(candidates(nodes, key, self.strings))

        if has('shenyan_onboarding_skip'):
            return 'intro' if not has('app_open_navigation') else None
        if self.tagged(nodes, 'trail-management'):
            controls = [self.tagged(nodes, 'trail-management-'+name, action=True)
                        for name in ('settings', 'tools')]
            return 'management' if all(len(c) == 1 for c in controls) and has('common_back') else None
        history = self.tagged(nodes, 'trail-history-new', action=True)
        if history or self.tagged(nodes, 'sy-global-glass-drawer'):
            if any(n.get('resource-id', '').split(':id/')[-1] == 'drawer-feature-actions' for n in nodes):
                raise RuntimeError('Legacy primary destinations are still in the history surface')
            if any(line.strip() in RETIRED_ENTRIES | {'群聊', '聊天模式'} for n in nodes
                   for field in ('text', 'content-desc') for line in n.get(field, '').splitlines()):
                raise RuntimeError('Retired entry visible in Trail history')
            return 'history' if len(history) == 1 and self.tagged(nodes, 'trail-history-close', action=True) else None
        anchors = {route: self.tagged(nodes, tag, action=True) for route, tag in TRAIL_ANCHORS.items()}
        if any(anchors.values()):
            if any(len(n) != 1 for n in anchors.values()):
                return None
            selected = [route for route, n in anchors.items() if n[0].get('selected') == 'true']
            if len(selected) != 1:
                return None
            route = selected[0]
            if route == 'home':
                has_editor = any(n.get('class') == 'android.widget.EditText' and n.get('enabled') != 'false'
                                 for n in nodes)
                # Disabled draft actions still need their real accessibility descriptions.
                controls = ('chat_composer_send', 'local_execution_options')
                return route if has('app_open_navigation') and has('local_session_actions') and has_editor and all(
                    any(n.get('content-desc') == self.strings[key] for n in nodes) for key in controls) else None
            spec = self.pages[route][1:]
            if route == 'tasks-work':
                spec = (*spec, 'tasks_board_running', 'tasks_board_history')
            return route if all(has(key) for key in spec) else None
        if not has('common_back'):
            return None
        matches = [route for route in ('tools', 'settings-root') if all(has(key) for key in self.pages[route][1:])]
        return matches[0] if len(matches) == 1 else None

    def tap_tag(self, tree, tag, route):
        if self.route(tree) != route:
            raise RuntimeError('Lost Trail navigation source for '+tag)
        matches = self.tagged(visible(tree, self.package), tag, action=True)
        if len(matches) != 1:
            raise RuntimeError('Expected one real Trail navigation control: '+tag)
        x1, y1, x2, y2 = bounds(matches[0])
        self.adb('shell', '-n', 'input', 'tap', str((x1+x2)//2), str((y1+y2)//2))

    def back_to(self, route):
        self.adb('shell', '-n', 'input', 'keyevent', '4')
        return self.wait(route)

    def walk(self):
        home = self.start()
        self.tap(home, 'app_open_navigation', 'home')
        self.capture('sidebar-work', 'history')
        self.back_to('home')
        home = self.capture('home-work', 'home')
        for route in ('workspace', 'tasks-work'):
            self.tap_tag(home, TRAIL_ANCHORS[route], 'home')
            self.capture(route, route)
            home = self.back_to('home')
            self.visited[route].update(entered_via='primary-anchor', returned_to='home')
        self.tap(home, 'trail_manage', 'home')
        self.capture('management', 'management')
        home = self.back_to('home')
        self.visited['management']['returned_to'] = 'home'
        for route, choice in (('tools', 'tools'), ('settings-root', 'settings')):
            self.tap(home, 'trail_manage', 'home')
            self.tap_tag(self.wait('management'), 'trail-management-'+choice, 'management')
            self.capture(route, route)
            self.back_to('management')
            home = self.back_to('home')
            self.visited[route].update(entered_via='management', returned_via='management', returned_to='home')
        self.adb('shell', '-n', 'am', 'force-stop', self.package)
        expected = {'home-initial': 'home', 'sidebar-work': 'history', 'home-work': 'home',
                    'management': 'management', **{route: route for route in self.pages}}
        if any(self.visited.get(name, {}).get('observed') != route for name, route in expected.items()):
            raise RuntimeError('Incomplete Trail navigation evidence')


class PublishedReleaseTour(Tour):
    pages = PUBLISHED_PAGES
    workbench = False
    target_route = None

    def visit(self, home, route, entry):
        self.target_route = route
        result = super().visit(home, route, entry)
        self.target_route = None
        return result

    def install(self, apk, digest):
        installed = super().install(apk, digest)
        # The reviewed releases use the first supported device ABI, not the first one
        # packaged. Inspect only known manifest paths. This never substitutes for a tour.
        supported = ('arm64-v8a', 'x86_64')
        choice = next((abi for abi in installed['abis'].split(',') if abi in supported), None)
        with ZipFile(apk) as archive:
            names = set(archive.namelist())
        packaged = {
            runtime: [abi for abi in supported if f'assets/runtime/{runtime}/{abi}/libraries.tsv' in names]
            for runtime in ('git', 'node', 'python')
        }
        installed['runtime_manifests'] = {
            'device_choice': choice, 'packaged': packaged,
            'missing': [f'assets/runtime/{runtime}/{choice}/libraries.tsv'
                        for runtime, abis in packaged.items() if choice and choice not in abis],
        }
        return installed


# PublishedReleaseTour wraps the workbench journey with release-only install
# checks and failure attribution; it must precede WorkbenchTour in the MRO.
class PublishedWorkbenchTour(PublishedReleaseTour, WorkbenchTour):
    contract = 'published-workbench-v1'
    workbench = True
    releases = WORKBENCH_RELEASES
    strings = WORKBENCH_STRINGS
    pages = WORKBENCH_PAGES


class PublishedWarmWorkbenchTour(PublishedWorkbenchTour):
    contract = 'published-workbench-v2'
    releases = WARM_WORKBENCH_RELEASES
    strings = WARM_WORKBENCH_STRINGS
    pages = WARM_WORKBENCH_PAGES


class UnifiedReleaseTour(PublishedReleaseTour):
    contract = 'published-unified-v1'
    releases = UNIFIED_RELEASES
    strings = UNIFIED_STRINGS


class LegacyReleaseTour(PublishedReleaseTour):
    """Only for verified, fresh dual-mode releases. Never used by Debug or optimized."""
    contract = 'published-dual-v1'
    releases = LEGACY_RELEASES
    strings = LEGACY_STRINGS
    mode = None

    def route(self, tree):
        nodes = visible(tree, self.package)

        def has(key):
            return bool(candidates(nodes, key, self.strings))

        if has('shenyan_onboarding_skip'):
            return 'intro' if not has('app_open_navigation') else None
        tabs = ('local_usage_work', 'local_usage_chat')
        if any(map(has, tabs)) or sum(has(spec[0]) for spec in LEGACY_PAGES.values()) >= 2:
            if has('common_back') or not all(map(has, (*tabs, 'settings_title'))):
                return None
            work = [has(key) for key in ('chatlist_workspace_files', 'tasks_title', 'tools_title')]
            chat = [has(key) for key in ('persona_gallery_title', 'local_group_chat_title',
                                          'chat_diary_title', 'tasks_chat_title')]
            if all(work) and not any(chat) and self.mode in (None, 'work'):
                return 'sidebar'
            if all(chat) and not any(work) and self.mode in (None, 'chat'):
                return 'sidebar'
            return None
        if has('app_open_navigation'):
            if (has('common_back') or not has('local_session_actions') or not has('chatlist_new_session')
                    or not any(n.get('class') == 'android.widget.EditText' and n.get('enabled') == 'true'
                               for n in nodes)):
                return None
            work = has('local_team_mode_short')
            # On a fresh release install the Chat header is unbound. Compose may
            # merge its name and secondary text into separate lines.
            chat = has('local_chat_composer_no_persona_hint') or any(
                n.get('text', '').splitlines()[:1] == [self.strings['local_chat_no_persona']]
                for n in nodes if n.get('enabled') != 'false')
            if work == chat or self.mode not in (None, 'work' if work else 'chat'):
                return None
            return 'home'
        if not has('common_back'):
            return None
        matches = [page for page, spec in LEGACY_PAGES.items() if all(map(has, spec[1:]))]
        return matches[0] if len(matches) == 1 else None

    def walk(self):
        home = self.start()
        for mode, routes in LEGACY_GROUPS.items():
            self.tap(home, 'app_open_navigation', 'home')
            drawer = self.wait('sidebar')
            if not candidates(visible(drawer, self.package), LEGACY_PAGES[routes[0]][0], self.strings):
                self.tap(drawer, 'local_usage_' + mode, 'sidebar')
            self.mode = mode
            self.capture('sidebar-' + mode, 'sidebar')
            self.back_home()
            home = self.capture('home-' + mode, 'home')
            for route in routes:
                home = self.visit(home, route, LEGACY_PAGES[route][0])
                self.visited[route]['drawer'] = mode
        self.adb('shell', '-n', 'am', 'force-stop', self.package)
        if any(self.visited.get(route, {}).get('returned_to') != 'home' for route in LEGACY_PAGES):
            raise RuntimeError('Incomplete dual-mode release tour')


class OptimizedTour(Tour):
    """An explicitly selected, isolated fixture device with QA777A and QA777B already seeded.

    Build :app:assembleOptimized for the chosen ABI, record its tree and digest in the
    build job, and pass those values here. Never clear app data or send a model request.
    """
    history_route = 'sidebar'

    def __init__(self, package, out, abi, serial, build_tree, aapt2):
        super().__init__(package, out)
        self.abi, self.build_tree, self.aapt2 = abi, build_tree, aapt2
        self.adb_prefix = ['adb', '-s', serial]

    def install(self, apk, digest):
        if (self.package != PACKAGES[1] or not (self.adb_prefix[-1] or '').strip()
                or self.abi not in ('arm64-v8a', 'x86_64')
                or not re.fullmatch('[a-f0-9]{40}', self.build_tree or '')):
            raise RuntimeError('Provide the optimized package, target serial, ABI and build tree')
        tree = subprocess.run(['git', 'rev-parse', 'HEAD^{tree}'], cwd=ROOT, text=True,
                              capture_output=True, timeout=20, check=True).stdout.strip()
        if tree != self.build_tree:
            raise RuntimeError('Checked-out tree differs from the candidate build tree')
        # Optimized shares the debug package name. Check the artifact, not just its label.
        info = subprocess.run([self.aapt2, 'dump', 'badging', str(apk)], check=True,
                              text=True, capture_output=True, timeout=60).stdout
        package = re.search(r"^package: name='([^']+)'", info, re.MULTILINE)
        native = re.search(r'^native-code:(.*)$', info, re.MULTILINE)
        if (not package or package.group(1) != self.package or 'application-debuggable' in info
                or not native or self.abi not in re.findall(r"'([^']+)'", native.group(1))):
            raise RuntimeError('Expected a non-debuggable optimized APK for the requested package and ABI')
        abis = self.adb('shell', '-n', 'getprop', 'ro.product.cpu.abilist').decode().strip().split(',')
        api = self.adb('shell', '-n', 'getprop', 'ro.build.version.sdk').decode().strip()
        if self.abi not in abis or api not in ('36', '37'):
            raise RuntimeError('Expected Android 16/17 with matching device ABI')
        installed = super().install(apk, digest)
        state = (self.out/'package-state.txt').read_text()
        if not re.search(r'\bprimaryCpuAbi=' + re.escape(self.abi) + r'\s*$', state, re.MULTILINE):
            raise RuntimeError('Installed primary ABI does not match the requested test')
        self.digest, self.path = digest, installed['installed_path']
        return {**installed, 'abi': self.abi, 'build_tree': self.build_tree,
                'variant': 'optimized', 'fixtures': ['QA777A', 'QA777B']}

    def stop(self):
        self.adb('shell', '-n', 'am', 'force-stop', self.package)
        probe = subprocess.run([*self.adb_prefix, 'shell', '-n', 'pidof', self.package],
                               capture_output=True, timeout=20)
        if probe.returncode != 1 or probe.stdout.strip() or probe.stderr.strip():
            raise RuntimeError('Application process did not stop cleanly')

    @staticmethod
    def title(node, label):
        # Compose can merge the heading with a status on a separate line.
        return node.get('text', '').splitlines()[:1] == [label]

    def has_header(self, home, label):
        nodes = visible(home, self.package)
        nav = candidates(nodes, 'app_open_navigation')
        if len(nav) != 1:
            return False
        _, top, _, bottom = nav.pop()
        titles = [node for node in nodes if self.title(node, label)
                  and bounds(node)[1] < bottom and bounds(node)[3] > top]
        return len(titles) == 1

    def session_frame(self, name, label):
        home = self.capture(name, 'home', accept=lambda tree: self.has_header(tree, label))
        self.visited[name]['session'] = label
        return home

    def switch(self, home, label, name):
        self.tap(home, 'app_open_navigation', 'home')
        drawer = self.wait(self.history_route)
        rows = [node for node in visible(drawer, self.package)
                if node.get('clickable') == 'true' and node.get('enabled') != 'false'
                and any(self.title(child, label) for child in node.iter('node'))]
        if len(rows) != 1:
            raise RuntimeError('Expected one visible synthetic session row: ' + label)
        x1, y1, x2, y2 = bounds(rows[0])
        self.adb('shell', '-n', 'input', 'tap', str((x1+x2)//2), str((y1+y2)//2))
        return self.session_frame(name, label)

    def workspace_visit(self, home):
        self.tap(home, 'app_open_navigation', 'home')
        self.tap(self.wait('sidebar'), 'chatlist_workspace_files', 'sidebar')
        self.capture('workspace', 'workspace')
        return self.back_home(from_page=True)

    def walk(self):
        self.stop()
        home = self.switch(self.start(), 'QA777A', 'optimized-session-a')
        home = self.switch(home, 'QA777B', 'optimized-session-b')
        if not self.has_header(self.workspace_visit(home), 'QA777B'):
            raise RuntimeError('Did not return to QA777B')
        self.visited['workspace']['returned_to'] = 'home'
        self.stop()
        self.launch()
        self.wait('home', timeout=60)
        self.session_frame('optimized-reopened', 'QA777B')
        if self.installed_path(self.digest) != self.path:
            raise RuntimeError('Installed artifact changed during optimized acceptance')


class OptimizedTrailTour(OptimizedTour, TrailTour):
    """The same preflight and restart proof with Trail's real history and project anchor."""
    history_route = 'history'

    def workspace_visit(self, home):
        self.tap_tag(home, TRAIL_ANCHORS['workspace'], 'home')
        self.capture('workspace', 'workspace')
        return self.back_to('home')


def run(apk, package, out, expected=None, *, optimized_abi=None, serial=None,
        build_tree=None, aapt2='aapt2', baseline_tag=None, baseline_commit=None, trail_candidate=False):
    out.mkdir(parents=True, exist_ok=True)
    for marker in ('coverage.json', 'failure.json', 'failure.xml'):
        (out/marker).unlink(missing_ok=True)
    with tempfile.TemporaryDirectory(dir=out) as scratch:
        release = package == PACKAGES[0]
        tour = None
        receipt_info = {'run_id': uuid.uuid4().hex, 'package': package}
        try:
            if release:
                if trail_candidate:
                    raise RuntimeError('A signed release cannot use a candidate contract')
                receipt_info.update(baseline_tag=baseline_tag, baseline_commit=baseline_commit)
                profiles = [cls for cls in (LegacyReleaseTour, UnifiedReleaseTour, PublishedWorkbenchTour,
                                            PublishedWarmWorkbenchTour)
                            if cls.releases.get(baseline_tag) == (baseline_commit, expected)]
                if optimized_abi is not None or not expected or not baseline_tag or len(profiles) != 1:
                    raise RuntimeError('Unreviewed release tag, source or digest; no baseline contract')
                tour = profiles[0](package, Path(scratch))
                receipt_info['contract'] = tour.contract
            elif baseline_tag is not None or baseline_commit is not None:
                raise RuntimeError('A candidate cannot select a release contract')
            elif optimized_abi is not None:
                kind = OptimizedTrailTour if trail_candidate else OptimizedTour
                tour = kind(package, Path(scratch), optimized_abi, serial, build_tree, aapt2)
                receipt_info['contract'] = 'optimized-trail-restart-v1' if trail_candidate else 'optimized-restart-v1'
            elif trail_candidate:
                tour = TrailTour(package, Path(scratch))
                receipt_info['contract'] = 'candidate-trail-v1'
            else:
                tour = WorkbenchTour(package, Path(scratch))
                receipt_info['contract'] = 'candidate-workbench-v3'
            if optimized_abi is not None and not expected:
                raise RuntimeError('Optimized acceptance requires a build SHA-256')
            if optimized_abi is None and (serial or build_tree):
                raise RuntimeError('Explicit device selection requires --optimized-abi')
            with apk.open('rb') as stream:
                digest = hashlib.file_digest(stream, 'sha256').hexdigest()
            if package not in PACKAGES or (expected is not None and digest != expected):
                raise RuntimeError('Unexpected package or APK SHA256')
            receipt_info['apk_sha256'] = digest
            installed = {**tour.install(apk, digest), **receipt_info}
            receipt_info.update(installed)
            if release and installed['version'] != baseline_tag.removeprefix('v'):
                raise RuntimeError('Installed versionName differs from the reviewed release tag')
            (tour.out/'installed.json').write_text(json.dumps(installed, indent=2))
            tour.walk()
            evidence = {**installed, 'captured': list(tour.visited), 'routes': tour.visited}
            for path in tour.out.iterdir():
                path.replace(out/path.name)
            # Publish a success manifest last, after all routes and their returns passed.
            receipt = tour.out/'coverage.json'
            receipt.write_text(json.dumps(evidence, ensure_ascii=False, indent=2))
            receipt.replace(out/receipt.name)
            return evidence
        except Exception as exc:
            if isinstance(tour, PublishedReleaseTour) and tour.target_route is not None:
                receipt_info['target_route'] = tour.target_route
                exc.add_note(f"Published page visit: target={tour.target_route}; "
                             f"runtime_manifests={receipt_info['runtime_manifests']}")
            if tour is not None and tour.last is not None:
                ET.ElementTree(tour.last).write(out/'failure.xml', encoding='utf-8')
            (out/'failure.json').write_text(json.dumps({**receipt_info, 'error': str(exc)}, ensure_ascii=False))
            raise


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apk', type=Path, required=True)
    parser.add_argument('--package', choices=PACKAGES, required=True)
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--expected-sha256')
    parser.add_argument('--baseline-tag', help='Exact published release tag, never for candidates')
    parser.add_argument('--baseline-commit', help='GitHub release target SHA for this published APK')
    parser.add_argument('--optimized-abi', choices=('x86_64', 'arm64-v8a'),
                        help='Run optimized cold start, switch QA777A to QA777B, visit workspace and restart')
    parser.add_argument('--serial', help='Authorized isolated test device with the two fixture sessions')
    parser.add_argument('--build-tree', help='Git tree recorded alongside --expected-sha256 by the build job')
    parser.add_argument('--aapt2', default='aapt2')
    parser.add_argument('--trail-candidate', action='store_true', help='Use Trail navigation for a debug APK or an explicitly selected optimized build')
    args = parser.parse_args()
    print(json.dumps(run(args.apk, args.package, args.output, args.expected_sha256,
                         optimized_abi=args.optimized_abi, serial=args.serial, build_tree=args.build_tree,
                         aapt2=args.aapt2, baseline_tag=args.baseline_tag,
                         baseline_commit=args.baseline_commit, trail_candidate=args.trail_candidate), ensure_ascii=False))
