"""Isolated fake-adb checks for video and route evidence, without a device."""
import hashlib
import json
import os
import subprocess
import sys
from pathlib import Path
import tempfile
import time
import unittest
from device_video import DeviceVideoRecorder
from component_evidence import check_frames, expected_frames

ADB_STUB = r'''#!/usr/bin/env python3
import os,sys,time,signal,shutil
from pathlib import Path
store=Path(os.environ['FAKE_ADB_STORE']);store.mkdir(exist_ok=True)
args=sys.argv[1:]
if args[:2]==['shell','-n']:args=args[2:]
if args[0]=='mkdir':sys.exit(0)
if args[0]=='pidof':
 f=store/'pid'
 if f.exists():
  try:os.kill(int(f.read_text()),0);print(f.read_text());sys.exit(0)
  except ProcessLookupError:pass
 sys.exit(1)
if args[0]=='kill':
 try:os.kill(int(args[-1]),signal.SIGINT)
 except ProcessLookupError:pass
 sys.exit(0)
if args[0]=='screenrecord':
 if os.environ.get('FAKE_ADB_EARLY_EXIT130')=='1':sys.exit(130)
 if not args[-1].startswith('/data/local/tmp/'):raise Exception('Use device shell-writable storage')
 dest=store/Path(args[-1]).name
 quitting=False
 def stop(sig,frame):
  global quitting
  quitting=True
 signal.signal(signal.SIGINT,stop)
 sequence=store/'sequence'
 index=int(sequence.read_text())+1 if sequence.exists() else 1
 sequence.write_text(str(index))
 slow=os.environ.get('FAKE_ADB_DELAY_CLIP')==str(index)
 if slow:
  (store/'delayed-clip-started').write_text(str(index))
  time.sleep(.45)
 (store/'pid').write_text(str(os.getpid()))
 end=time.monotonic()+(4 if slow else float(args[2])*.01)
 while not quitting and time.monotonic()<end:time.sleep(.025)
 dest.write_bytes(b'\0\0\0\x18ftypisom'+b'0'*1024)
 (store/'pid').unlink(missing_ok=True)
 sys.exit(130 if quitting and os.environ.get('FAKE_ADB_STOP_EXIT130')=='1' else 0)
if args[0]=='pull':
 if os.environ.get('FAKE_ADB_FAIL_PULL')=='1':
  sys.stderr.write('simulated interrupted transfer')
  sys.exit(23)
 shutil.copyfile(store/Path(args[1]).name, args[2]);sys.exit(0)
if args[0]=='rm':(store/Path(args[-1]).name).unlink(missing_ok=True);sys.exit(0)
raise Exception(args)
'''

class MotionSettingsTest(unittest.TestCase):
    keys = ('window_animation_scale', 'transition_animation_scale', 'animator_duration_scale')

    def fake_device(self):
        values = dict(zip(self.keys, ('0', '0.0', 'null'), strict=True))
        calls = []

        def checked(argv):
            self.assertEqual(argv[:5], ['adb', 'shell', '-n', 'settings', argv[4]])
            action, namespace, key = argv[4:7]
            self.assertIn(action, ('get', 'put', 'delete'))
            self.assertEqual(namespace, 'global')
            self.assertIn(key, values)
            calls.append(action)
            if action == 'get':
                return values[key] + '\r\n'
            values[key] = argv[7] if action == 'put' else 'null'
            return ''

        return values, calls, checked

    def test_normal_motion_restores_numeric_and_absent_settings(self):
        from device_video import normal_animation_scales
        values, _, checked = self.fake_device()
        original = values.copy()
        with normal_animation_scales(checked) as active:
            self.assertEqual(active, {key: '1.0' for key in self.keys})
            self.assertEqual(active, values)
        self.assertEqual(values, original)

    def test_failed_instrumentation_still_restores_device(self):
        from device_video import normal_animation_scales
        values, _, checked = self.fake_device()
        original = values.copy()
        with self.assertRaisesRegex(RuntimeError, 'real test red'):
            with normal_animation_scales(checked):
                raise RuntimeError('real test red')
        self.assertEqual(values, original)

    def test_a_setting_write_that_reports_failure_is_reverted(self):
        from device_video import normal_animation_scales
        values, _, real_checked = self.fake_device()
        original = values.copy()

        def checked(argv):
            result = real_checked(argv)
            if argv[4:] == ['put', 'global', self.keys[1], '1.0']:
                raise RuntimeError('settings command interrupted after write')
            return result

        with self.assertRaisesRegex(RuntimeError, 'interrupted after write'):
            with normal_animation_scales(checked):
                self.fail('must not run instrumented test after an ambiguous write')
        self.assertEqual(values, original)

    def test_bad_settings_response_stops_before_any_mutation(self):
        from device_video import normal_animation_scales
        values, calls, checked = self.fake_device()
        values[self.keys[1]] = 'unexpected'
        with self.assertRaisesRegex(RuntimeError, 'animation scale'):
            with normal_animation_scales(checked):
                self.fail('must not run when the original setting is unknown')
        self.assertTrue(calls)
        self.assertTrue(all(x == 'get' for x in calls))


class VideoTest(unittest.TestCase):
    def setup_recorder(self, root, **kwargs):
        adb=root/'adb'
        adb.write_text(ADB_STUB)
        adb.chmod(0o755)
        os.environ['FAKE_ADB_STORE']=str(root/'remote')
        return DeviceVideoRecorder(root/'videos','main-tour',adb=str(adb),**kwargs)

    def test_early_stop_finalizes_mp4(self):
        with tempfile.TemporaryDirectory() as d:
            root=Path(d)
            rec=self.setup_recorder(root)
            rec.start()
            time.sleep(.1)
            receipt=rec.stop()
            self.assertEqual(len(receipt['clips']),1)
            self.assertTrue((root/'videos'/'part-001.mp4').exists())

    def test_controlled_sigint_130_still_preserves_valid_mp4(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            rec = self.setup_recorder(root)
            os.environ['FAKE_ADB_STOP_EXIT130'] = '1'
            try:
                rec.start()
                time.sleep(.1)
                receipt = rec.stop()
                self.assertEqual(receipt['errors'], [])
                self.assertEqual(len(receipt['clips']), 1)
                self.assertTrue((root / 'videos' / 'part-001.mp4').exists())
                self.assertEqual(receipt['clips'][0]['sha256'],
                                 hashlib.sha256((root / 'videos' / 'part-001.mp4').read_bytes()).hexdigest())
            finally:
                os.environ.pop('FAKE_ADB_STOP_EXIT130', None)

    def test_unexpected_adb_exit_130_remains_a_failure(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            rec = self.setup_recorder(root)
            os.environ['FAKE_ADB_EARLY_EXIT130'] = '1'
            try:
                with self.assertRaisesRegex(RuntimeError, 'screenrecord 退出 130'):
                    rec.start()
            finally:
                os.environ.pop('FAKE_ADB_EARLY_EXIT130', None)

    def test_long_journey_rolls_over_and_keeps_all_parts(self):
        with tempfile.TemporaryDirectory() as d:
            root=Path(d)
            rec=self.setup_recorder(root,seconds=30)
            # Keep the third segment running after two genuine rollovers.
            # An arbitrary 1.2 s sleep can land inside process startup and
            # interrupt Python before its SIGINT handler has been installed.
            os.environ['FAKE_ADB_DELAY_CLIP'] = '3'
            try:
                rec.start()
                marker=root/'remote'/'delayed-clip-started'
                remote_pid=root/'remote'/'pid'
                deadline=time.monotonic()+6
                while time.monotonic()<deadline:
                    if marker.exists() and remote_pid.exists() and (
                        remote_pid.stat().st_mtime_ns > marker.stat().st_mtime_ns
                    ):
                        break
                    time.sleep(.025)
                self.assertTrue(marker.exists(), 'Third screenrecord segment should start')
                self.assertTrue(remote_pid.exists(), 'Third screenrecord should be recording')
                self.assertGreater(remote_pid.stat().st_mtime_ns, marker.stat().st_mtime_ns)
                receipt=rec.stop()
                self.assertGreaterEqual(len(receipt['clips']),3)
                self.assertTrue(all((root/'videos'/x['file']).exists() for x in receipt['clips']))
                self.assertEqual(json.loads((root/'videos'/'manifest.json').read_text())['name'],'main-tour')
            finally:
                os.environ.pop('FAKE_ADB_DELAY_CLIP', None)


    def test_stopping_during_rollover_waits_for_remote_recorder(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            rec = self.setup_recorder(root, seconds=30)
            os.environ['FAKE_ADB_DELAY_CLIP'] = '2'
            try:
                rec.start()
                deadline = time.monotonic() + 5
                marker = root / 'remote' / 'delayed-clip-started'
                while not marker.exists() and time.monotonic() < deadline:
                    time.sleep(.025)
                self.assertTrue(marker.exists(), 'Second clip must have begun launching')
                started = time.monotonic()
                receipt = rec.stop()
                self.assertLess(time.monotonic() - started, 2)
                self.assertGreaterEqual(len(receipt['clips']), 2)
                self.assertEqual(receipt['errors'], [])
            finally:
                os.environ.pop('FAKE_ADB_DELAY_CLIP', None)

    def test_failed_transfer_never_deletes_only_recording(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            rec = self.setup_recorder(root)
            rec.start()
            time.sleep(.1)
            os.environ["FAKE_ADB_FAIL_PULL"] = "1"
            try:
                with self.assertRaisesRegex(RuntimeError, "无法保存"):
                    rec.stop()
            finally:
                os.environ.pop("FAKE_ADB_FAIL_PULL", None)
            receipt = json.loads((root / "videos" / "manifest.json").read_text())
            self.assertEqual(len(receipt["unrecovered_device_clips"]), 1)
            self.assertTrue(list((root / "remote").glob("*.mp4")))
            self.assertEqual(receipt["clips"], [])

    def test_cli_preserves_video_when_wrapped_test_fails(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            adb = root / 'adb'
            adb.write_text(ADB_STUB)
            adb.chmod(0o755)
            env = dict(os.environ, FAKE_ADB_STORE=str(root / 'remote'))
            command = [sys.executable, str(Path(__file__).with_name('device_video.py')),
                       '--name', 'extension-market', '--output', str(root / 'output'),
                       '--adb', str(adb), '--', sys.executable, '-c', 'import sys;sys.exit(7)']
            result = subprocess.run(command, env=env, capture_output=True, text=True, timeout=35)
            self.assertEqual(result.returncode, 7, result.stderr)
            self.assertTrue((root / 'output' / 'extension-market' / 'part-001.mp4').exists())

class PageEvidenceTest(unittest.TestCase):
    """Synthetic UIAutomator outputs only: no ADB process or real APK is used."""
    package = 'com.sy220284.dshmobile.debug'
    screens = {
        'home': ['打开侧栏', '新建会话', '对话操作', '团队'],
        'sidebar': ['工作区文件', '定时任务', '设置', '能力中心', '人设图集', '人物手记'],
        'workspace': ['返回', '工作区文件', '刷新', '搜索文件名或路径'],
        'tasks-work': ['返回', '定时任务', '新建自动化'],
        'tools': ['返回', '能力中心', '刷新能力状态', '发现'],
        'settings-root': ['返回', '设置', '搜索设置', '模型与账户'],
        'personas': ['返回', '人设图集', '添加人物'],
        'diary': ['返回', '人物手记', '写给自己的一点心里话'],
    }

    # Reviewed .427 labels. Future candidates may diverge independently.
    workbench_427 = {
        'home': ['打开侧栏', '对话操作', '执行选项', '发送消息'],
        'sidebar': ['会话首页', '项目与文件', '任务与自动化', '管理'],
        'management': ['能力与连接', '设置'],
        'workspace': ['返回', '项目与文件', '刷新', '搜索文件名或路径', '任务文件', '交付成果'],
        'tasks-work': ['返回', '任务与自动化', '待处理', '运行中', '定时', '历史', '新建自动化'],
        'tools': ['返回', '能力与连接', '刷新能力状态', '发现'],
        'settings-root': ['返回', '设置', '搜索设置', 'API 模型配置'],
    }

    workbench_428 = {
        **workbench_427,
        'workspace': ['返回', '项目与文件', '刷新', '整个工作区 · 文件名或路径', '任务文件', '交付成果'],
    }
    candidate = {route: labels[:] for route, labels in workbench_428.items()}
    workbench_tag = 'v0.12.0-777.427'
    workbench_commit = '17626c171e8440e42b97f44f1de3f61425a08dff'
    workbench_digest = 'e9621ce2fea6aae577c309fa29423a15401006b7d464dfb9bdcd4beac4ad2e44'
    warm_tag = 'v0.12.0-777.428'
    warm_commit = 'f2b89a3fb3eb960304ed00f111ff7977b1728fc3'
    warm_digest = '62571d73c11add64bfe19026c0c7383e2271f061cb8ea8119d8877dd42761ff0'

    @classmethod
    def setUpClass(cls):
        import importlib.util
        spec = importlib.util.spec_from_file_location('page_audit', Path(__file__).with_name('native-page-audit.py'))
        cls.audit = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(cls.audit)

    def frame(self, screen, package=None, extra=(), offset=0):
        import xml.etree.ElementTree as ET
        root = ET.Element('hierarchy')
        app = ET.SubElement(root, 'node', package=package or self.package, bounds='[0,0][320,640]')
        labels = self.screens if package == self.audit.PACKAGES[0] else {**self.screens, **self.candidate}
        for i, text in enumerate(labels[screen] + list(extra)):
            desc = text in ('打开侧栏', '新建会话', '对话操作', '返回', '刷新', '新建自动化', '搜索设置', '刷新能力状态', '执行选项', '发送消息')
            top = 10 + 50*i + offset
            ET.SubElement(app, 'node', {
                'package': package or self.package, 'content-desc' if desc else 'text': text,
                'bounds': f'[10,{top}][110,{top+40}]', 'enabled': 'true',
            })
        if screen == 'home':
            ET.SubElement(app, 'node', {'class': 'android.widget.EditText', 'package': package or self.package,
                                       'bounds': '[10,510][310,570]', 'enabled': 'true'})
        return root

    @staticmethod
    def png():
        import struct, zlib
        def chunk(kind, data):
            return struct.pack('>I', len(data)) + kind + data + struct.pack('>I', zlib.crc32(kind + data))
        return (b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>2I5B', 320, 640, 8, 2, 0, 0, 0)) +
                chunk(b'IDAT', zlib.compress(bytes(640*961))) + chunk(b'IEND', b''))

    def trail_frame(self, screen):
        import xml.etree.ElementTree as ET
        package = self.package
        root = ET.Element('hierarchy')
        app = ET.SubElement(root,'node', package=package, bounds='[0,0][320,640]')

        def node(label='', tag='', clickable=False, selected=False, desc=False, **attrs):
            index = len(app)
            y = 5 + 32*index
            props = {'package': package, 'resource-id': tag,
                     'content-desc' if desc else 'text': label,
                     'clickable': str(clickable).lower(), 'selected': str(selected).lower(),
                     'enabled': 'true', 'bounds': f'[4,{y}][310,{y+31}]', **attrs}
            return ET.SubElement(app,'node',props)

        if screen in self.audit.TRAIL_ANCHORS:
            for route, tag in self.audit.TRAIL_ANCHORS.items():
                node(tag=tag, clickable=True, selected=screen==route)
        if screen == 'home':
            for key in ('app_open_navigation', 'trail_manage', 'local_session_actions'):
                node(self.audit.STRINGS[key], clickable=True, desc=True)
            for key in ('chat_composer_send', 'local_execution_options'):
                node(self.audit.STRINGS[key], clickable=True, desc=True, enabled='false')
            node(**{'class':'android.widget.EditText'})
        elif screen == 'history':
            node(tag='sy-global-glass-drawer')
            node(tag='trail-history-new', clickable=True)
            node(tag='trail-history-close', clickable=True)
        elif screen == 'management':
            node(tag='trail-management')
            node('返回', desc=True, clickable=True)
            node(tag='trail-management-tools', clickable=True)
            node(tag='trail-management-settings', clickable=True)
        else:
            for text in self.candidate[screen][1:]:
                node(text, desc=text in ('返回','刷新','新建自动化','刷新能力状态','搜索设置'))
            if screen not in self.audit.TRAIL_ANCHORS:
                node('返回', desc=True, clickable=True)
        return root

    def test_trail_identifies_real_selected_roots_and_rejects_wrong_windows_and_legacy_controls(self):
        import xml.etree.ElementTree as ET
        with tempfile.TemporaryDirectory() as raw:
            tour = self.audit.TrailTour(self.package, Path(raw))
            for route in ('home','workspace','tasks-work','history','management','tools','settings-root'):
                with self.subTest(route=route):
                    self.assertEqual(tour.route(self.trail_frame(route)), route)
            tree = self.trail_frame('home')
            project = tree.find(".//*[@resource-id='trail-anchor-projects']")
            project.set('selected','true')
            self.assertIsNone(tour.route(tree))
            project.set('selected','false')
            project.set('bounds','[1,1][1,1]')
            self.assertIsNone(tour.route(tree))
            historical = self.trail_frame('history')
            root = historical.find('node')
            legacy = ET.SubElement(root,'node', package=self.package, bounds='[25,60][250,110]',
                                   text='人物日记', enabled='false')
            with self.assertRaisesRegex(RuntimeError,'Retired entry'):
                tour.route(historical)
            legacy.attrib.update({'text':'前代入口组', 'resource-id':'drawer-feature-actions'})
            with self.assertRaisesRegex(RuntimeError,'Legacy primary destinations'):
                tour.route(historical)
            self.assertIsNone(tour.route(self.frame('home')))
            bad = self.trail_frame('home')
            bad.find('node').set('package',self.audit.PACKAGES[0])
            with self.assertRaisesRegex(RuntimeError,'Foreground window'):
                tour.route(bad)

    def test_trail_returns_from_each_management_destination_to_management_before_the_original_root(self):
        from unittest.mock import patch
        class Device:
            screens = {'home': [], 'history':['关闭'], 'management':['返回']}
            def __init__(self, testcase):
                self.testcase = testcase
                self.current = 'home'
                self.history = []
            def frame(self):
                return self.testcase.trail_frame(self.current)
            def move(self, target):
                self.history.append(self.current)
                self.current = target
            def adb(self, *args, **_):
                if args[:4] == ('shell','-n','input','keyevent'):
                    if not self.history:
                        raise AssertionError('Unexpected Back')
                    self.current = self.history.pop()
                elif args[:4] == ('shell','-n','input','tap'):
                    x, y = map(int,args[-2:])
                    for node in self.frame().find('node'):
                        l,t,r,b = self.testcase.audit.bounds(node)
                        if not (l <= x < r and t <= y < b):
                            continue
                        tag = node.get('resource-id')
                        choice = {v:k for k,v in self.testcase.audit.TRAIL_ANCHORS.items()}.get(tag)
                        if choice is None:
                            choice = {'trail-management-tools':'tools',
                                      'trail-management-settings':'settings-root'}.get(tag)
                        if choice is None:
                            label = node.get('content-desc')
                            choice = {self.testcase.audit.STRINGS['app_open_navigation']:'history',
                                      self.testcase.audit.STRINGS['trail_manage']:'management'}.get(label)
                        if choice is None:
                            raise AssertionError(node.attrib)
                        self.move(choice)
                        return b''
                    raise AssertionError((x,y))
                elif args == ('exec-out','screencap','-p'):
                    return self.testcase.png()
                return b''
        with tempfile.TemporaryDirectory() as raw:
            device = Device(self)
            tour = self.audit.TrailTour(self.package, Path(raw))
            with patch.object(tour,'tree',side_effect=device.frame), patch.object(tour,'adb',side_effect=device.adb),                  patch.object(tour,'launch'), patch.object(self.audit.time,'sleep'):
                tour.walk()
            self.assertEqual(device.current,'home')
            self.assertEqual(device.history,[])
            self.assertEqual(tour.visited['sidebar-work']['observed'],'history')
            self.assertEqual(tour.visited['workspace']['entered_via'],'primary-anchor')
            self.assertEqual(tour.visited['management']['returned_to'],'home')
            self.assertEqual(tour.visited['tools']['returned_via'],'management')
            self.assertEqual(tour.visited['settings-root']['returned_via'],'management')

    def test_workspace_scope_does_not_alias_the_signed_427_placeholder(self):
        from unittest.mock import patch
        with patch.dict(self.screens, self.workbench_427):
            signed = self.audit.PACKAGES[0]
            historical = self.frame("workspace", signed)
            fresh = self.frame("workspace")
            def classify(tree, package):
                return self.audit.identify(tree, package, pages=self.audit.WORKBENCH_PAGES,
                                           strings=self.audit.WORKBENCH_STRINGS)
            self.assertEqual(classify(historical, signed), "workspace")
            self.assertEqual(self.audit.identify(fresh, self.package), "workspace")
            self.assertNotEqual(self.audit.identify(historical, signed), "workspace")
            self.assertNotEqual(classify(fresh, self.package), "workspace")

    def test_route_anchors_distinguish_each_screen_from_the_drawer_and_all_others(self):
        for screen in self.candidate:
            with self.subTest(screen=screen):
                self.assertEqual(self.audit.identify(self.frame(screen), self.package), screen)
        for bad in (self.frame('sidebar', extra=['返回', '新建自动化']),
                    self.frame('workspace', extra=['任务与自动化', '设置']),
                    self.frame('diary', extra=['打开侧栏', '对话操作', '新建会话'])):
            self.assertNotIn(self.audit.identify(bad, self.package), self.audit.PAGES)

    def test_retired_entries_are_not_allowed_even_when_disabled_or_merged(self):
        for route in ('sidebar', 'management'):
            for field in ('content-desc', 'text'):
                for label in ('人设图集', '人物日记', '人物手记', '人物图库'):
                    tree = self.frame(route, extra=[''])
                    tree[0][-1].set(field, '旧入口\n' + label)
                    tree[0][-1].set('enabled', 'false')
                    with self.assertRaisesRegex(RuntimeError, 'Retired library entry'):
                        self.audit.identify(tree, self.package)
                    tree[0][-1].set('visible-to-user', 'false')
                    self.assertEqual(self.audit.identify(tree, self.package), route)
        menu = self.frame('sidebar', extra=self.candidate['management'])
        self.assertEqual(self.audit.identify(menu, self.package), 'management')

    def test_model_group_is_not_a_clickable_settings_destination(self):
        for key in ('visible-to-user', 'enabled'):
            tree = self.frame('settings-root', extra=['模型与账户'])
            tree[0][-2].set(key, 'false')
            self.assertIsNone(self.audit.identify(tree, self.package))
        published = self.audit.PACKAGES[0]
        self.assertEqual(self.audit.identify(self.frame('settings-root', published), published,
                                             strings=self.audit.UNIFIED_STRINGS,
                                             pages=self.audit.PUBLISHED_PAGES, workbench=False), 'settings-root')

    def test_current_home_accepts_disabled_draft_actions_not_labels_or_legacy_controls(self):
        tree = self.frame('home')
        for desc in ('执行选项', '发送消息'):
            icon = next(n for n in tree[0] if n.get('content-desc') == desc)
            icon.set('enabled', 'false')
            self.assertEqual(self.audit.identify(tree, self.package), 'home')
            icon.set('visible-to-user', 'false')
            self.assertIsNone(self.audit.identify(tree, self.package))
            icon.set('visible-to-user', 'true')
            icon.attrib.pop('content-desc')
            icon.set('text', desc)
            self.assertIsNone(self.audit.identify(tree, self.package))
            icon.set('content-desc', desc)
            icon.attrib.pop('text')
        old = self.frame('home', self.audit.PACKAGES[0])
        for node in old.iter('node'):
            node.set('package', self.package)
        self.assertIsNone(self.audit.identify(old, self.package))
        self.assertEqual(self.audit.identify(old, self.package, strings=self.audit.UNIFIED_STRINGS,
                                             pages=self.audit.PUBLISHED_PAGES, workbench=False), 'home')

    def test_current_task_board_rejects_an_empty_title_or_partial_set_of_tabs(self):
        original = self.frame('tasks-work')
        self.assertEqual(self.audit.identify(original, self.package), 'tasks-work')
        for label in ('待处理', '定时'):
            with self.subTest(label=label):
                tree = self.frame('tasks-work', extra=['全部', '创建定时任务', '还没有定时任务'])
                selector = next(n for n in tree[0] if n.get('text') == label)
                selector.set('enabled', 'false')
                self.assertIsNone(self.audit.identify(tree, self.package))
                selector.set('enabled', 'true')
                selector.set('visible-to-user', 'false')
                self.assertIsNone(self.audit.identify(tree, self.package))

    def test_archive_or_shared_label_and_hidden_action_cannot_identify_destination(self):
        for screen in self.candidate:
            tree = self.frame(screen)
            tree[0][-1].set('visible-to-user', 'false')
            if screen in ('home', 'tasks-work', 'sidebar', 'management', 'settings-root', 'tools'):
                self.assertNotEqual(self.audit.identify(tree, self.package), screen)
        loading = self.frame('tasks-work')
        loading[0][-1].set('enabled', 'false')
        self.assertIsNone(self.audit.identify(loading, self.package))
        with self.assertRaises(RuntimeError):
            self.audit.identify(self.frame('tools', package='other.app'), self.package)

    def run_capture(self, directory, frames, payload=None):
        from unittest.mock import Mock
        tour = self.audit.Tour(self.package, Path(directory))
        tour.tree = Mock(side_effect=frames)
        tour.adb = Mock(return_value=self.png() if payload is None else payload)
        return tour.capture('tasks-work', 'tasks-work')

    def test_screenshot_requires_same_target_before_and_after_pixels(self):
        target = self.frame('tasks-work')
        with tempfile.TemporaryDirectory() as tmp:
            self.run_capture(tmp, [target, target, target])
            self.assertTrue((Path(tmp)/'tasks-work.png').is_file())
        for bad in (self.frame('workspace'), self.frame('sidebar'), self.frame('home'),
                    self.frame('tasks-work', offset=12), self.frame('tasks-work', package='launcher')):
            with tempfile.TemporaryDirectory() as tmp:
                with self.assertRaises(RuntimeError):
                    self.run_capture(tmp, [target, target, bad])
                self.assertEqual(list(Path(tmp).iterdir()), [])
        with tempfile.TemporaryDirectory() as tmp:
            with self.assertRaises(RuntimeError):
                self.run_capture(tmp, [target]*3, self.png()[:-4])
            self.assertEqual(list(Path(tmp).iterdir()), [])

    def test_wrong_page_never_records_even_after_timeout_and_back_never_relaunches(self):
        from unittest.mock import Mock, patch
        with tempfile.TemporaryDirectory() as tmp:
            tour = self.audit.Tour(self.package, Path(tmp))
            tour.adb = Mock()
            tour.tree = Mock(return_value=self.frame('tools'))
            with patch.object(self.audit.time, 'monotonic', side_effect=[0, 1, 2, 50]), \
                    patch.object(self.audit.time, 'sleep'):
                with self.assertRaises(RuntimeError):
                    tour.capture('tasks-work', 'tasks-work')
            tour.adb.assert_not_called()
            tour.tree = Mock(return_value=self.frame('home', package='launcher'))
            with self.assertRaises(RuntimeError):
                tour.back_home()
            tour.adb.assert_called_once_with('shell', '-n', 'input', 'keyevent', '4')
            self.assertEqual(list(Path(tmp).iterdir()), [])

    unified_tag = 'v0.12.0-777.425'
    unified_commit = '12b17b29d7c38265a1d7b22bb71dc16e5e2220ed'
    unified_digest = 'd7d5d8b1fc40b1df0c1f990402d19d98a15d49d6804e056b4394c6f76e658b5c'

    def unified_walk(self, out, package, *, version='0.12.0-777.425', lose_tools=False, fault=None):
        from contextlib import ExitStack
        from unittest.mock import patch
        from zipfile import ZipFile

        release = package == self.audit.PACKAGES[0]
        signed_workbench = release and self.unified_tag in (self.workbench_tag, self.warm_tag)
        current = 'intro' if release else 'home'
        routes = ('workspace', 'tasks-work', 'settings-root', 'tools', 'personas', 'diary')
        def adb(*args):
            nonlocal current
            if 'tap' in args:
                if current == 'intro':
                    current = 'home'
                elif current == 'home':
                    current = 'sidebar'
                elif release and not signed_workbench:
                    self.assertEqual(current, 'sidebar')
                    current = routes[(int(args[-1])-30)//50]
                elif current == 'management':
                    current = ('tools', 'settings-root')[(int(args[-1])-30)//50]
                    if fault == 'wrong-menu-target':
                        current = 'settings-root'
                else:
                    self.assertEqual(current, 'sidebar')
                    current = ('home', 'workspace', 'tasks-work', 'management')[(int(args[-1])-30)//50]
            elif 'keyevent' in args:
                if current == 'management' and fault == 'stuck-management':
                    pass
                elif current == 'workspace' and fault == 'direct-home':
                    current = 'home'
                else:
                    current = 'sidebar' if current != 'sidebar' else 'home'
            elif 'screencap' in args:
                return self.png()
            elif 'force-stop' not in args:
                self.fail(args)
            return b''

        def frame():
            if current == 'tools' and lose_tools:
                return self.frame('tools', 'foreign.launcher')
            return self.frame(current, package)

        apk = out/'fixture.apk'
        with ZipFile(apk, 'w') as archive:
            for runtime in ('git', 'node', 'python'):
                archive.writestr(f'assets/runtime/{runtime}/arm64-v8a/libraries.tsv', b'fixture')
        digest = hashlib.sha256(apk.read_bytes()).hexdigest()
        installed = {'package': package, 'version': version, 'abis': 'arm64-v8a'}
        with ExitStack() as stack, patch.dict(self.screens, {'intro': ['跳过引导']}), \
                patch.object(self.audit.Tour, 'install', return_value=installed), \
                patch.object(self.audit.Tour, 'launch'), patch.object(self.audit.time, 'sleep'), \
                patch.object(self.audit.time, 'monotonic', side_effect=range(1000)), \
                patch.object(self.audit.Tour, 'tree', side_effect=frame), \
                patch.object(self.audit.Tour, 'adb', side_effect=adb):
            if release:
                # Only the fixture APK's digest is substituted. Release anchors must
                # remain usable if candidate navigation and copy change independently.
                registry = self.audit.UNIFIED_RELEASES
                if signed_workbench:
                    warm = self.unified_tag == self.warm_tag
                    registry = self.audit.WARM_WORKBENCH_RELEASES if warm else self.audit.WORKBENCH_RELEASES
                    stack.enter_context(patch.dict(self.screens, self.workbench_428 if warm else self.workbench_427))
                stack.enter_context(patch.dict(registry, {self.unified_tag: (self.unified_commit, digest)}))
                stack.enter_context(patch.dict(self.audit.STRINGS, {'tools_title': '新版工具'}))
                stack.enter_context(patch.dict(self.audit.PAGES, {'future': ('future', 'future')}))
                return self.audit.run(apk, package, out, digest, baseline_tag=self.unified_tag,
                                      baseline_commit=self.unified_commit)
            return self.audit.run(apk, package, out)

    def test_published_workbench_pins_signed_bytes_source_and_tag(self):
        from unittest.mock import patch
        tag, source, digest = self.workbench_tag, self.workbench_commit, self.workbench_digest
        package, debug = self.audit.PACKAGES
        with tempfile.TemporaryDirectory() as tmp, patch.object(self.audit.Tour, 'install') as install:
            out = Path(tmp)
            apk = out/'not-the-published.apk'
            apk.write_bytes(b'fixture')
            with self.assertRaisesRegex(RuntimeError, 'APK SHA256'):
                self.audit.run(apk, package, out, digest, baseline_tag=tag, baseline_commit=source)
            for pkg, label, commit, sha, abi in (
                    (package, tag, source, self.unified_digest, None),
                    (package, tag, self.unified_commit, digest, None),
                    (package, 'v0.12.0-777.426', source, digest, None),
                    (package, 'v0.12.0-777.428', source, digest, None),
                    (package, tag, source, digest, 'arm64-v8a'),
                    (debug, tag, source, digest, None)):
                with self.subTest(label=label, sha=sha, pkg=pkg, abi=abi), self.assertRaisesRegex(
                        RuntimeError, 'Unreviewed release|candidate cannot'):
                    self.audit.run(apk, pkg, out, sha, baseline_tag=label, baseline_commit=commit,
                                   optimized_abi=abi)
            install.assert_not_called()
            self.assertFalse((out/'coverage.json').exists())

    def test_published_428_requires_its_exact_identity_and_packaged_bytes(self):
        from unittest.mock import patch
        package, debug = self.audit.PACKAGES
        tag, source, digest = self.warm_tag, self.warm_commit, self.warm_digest
        with tempfile.TemporaryDirectory() as tmp, patch.object(self.audit.Tour, 'install') as install:
            out = Path(tmp)
            apk = out/'not-the-published.apk'
            apk.write_bytes(b'fixture')
            with self.assertRaisesRegex(RuntimeError, 'APK SHA256'):
                self.audit.run(apk, package, out, digest, baseline_tag=tag, baseline_commit=source)
            for version, commit, sha, pkg, abi in (
                (tag, self.workbench_commit, digest, package, None),
                (tag, source, self.workbench_digest, package, None),
                (self.workbench_tag, source, digest, package, None),
                ('v0.12.0-777.429', source, digest, package, None),
                (tag, source, digest, package, 'arm64-v8a'),
                (tag, source, digest, debug, None),
            ):
                with self.subTest(version=version, commit=commit, pkg=pkg, abi=abi), \
                        self.assertRaisesRegex(RuntimeError, 'Unreviewed release|candidate cannot'):
                    self.audit.run(apk, pkg, out, sha, baseline_tag=version, baseline_commit=commit,
                                   optimized_abi=abi)
            install.assert_not_called()
            self.assertFalse((out/'coverage.json').exists())

    def test_published_workbench_walk_uses_frozen_anchors_and_real_management_return(self):
        from unittest.mock import patch
        package = self.audit.PACKAGES[0]
        with patch.multiple(self, unified_tag=self.workbench_tag, unified_commit=self.workbench_commit):
            with tempfile.TemporaryDirectory() as tmp:
                out = Path(tmp)
                result = self.unified_walk(out, package, version=self.workbench_tag[1:])
                self.assertEqual(result, json.loads((out/'coverage.json').read_text()))
                self.assertEqual(result['contract'], 'published-workbench-v1')
                self.assertEqual((result['baseline_tag'], result['baseline_commit']),
                                 (self.workbench_tag, self.workbench_commit))
                self.assertEqual(set(result['captured']), {
                    'first-launch-0', 'home-initial', 'management', 'sidebar-work', 'home-work',
                    'workspace', 'tasks-work', 'tools', 'settings-root'})
                self.assertEqual(result['routes']['management']['returned_to'], 'sidebar')
                self.assertEqual(result['routes']['management']['home_entry'], 'home')
                for name in ('workspace', 'tasks-work', 'tools', 'settings-root'):
                    visit = result['routes'][name]
                    via = 'management' if name in ('tools', 'settings-root') else 'sidebar'
                    self.assertEqual((visit['observed'], visit['entered_via'], visit['returned_via'],
                                      visit['returned_to']), (name, via, 'sidebar', 'home'))
                    self.assertEqual(hashlib.sha256((out/(name+'.png')).read_bytes()).hexdigest(),
                                     visit['png_sha256'])
            for kwargs, error in (({'lose_tools': True}, 'Foreground window'),
                                  ({'version': '0.12.0-777.426'}, 'versionName'),
                                  ({'fault': 'direct-home'}, 'No stable application route'),
                                  ({'fault': 'stuck-management'}, 'No stable application route'),
                                  ({'fault': 'wrong-menu-target'}, 'No stable application route')):
                with self.subTest(kwargs=kwargs), tempfile.TemporaryDirectory() as tmp:
                    out = Path(tmp)
                    with self.assertRaisesRegex(RuntimeError, error):
                        self.unified_walk(out, package, **{'version': self.workbench_tag[1:], **kwargs})
                    failure = json.loads((out/'failure.json').read_text())
                    self.assertEqual(failure['contract'], 'published-workbench-v1')
                    if 'lose_tools' in kwargs:
                        self.assertEqual(failure['target_route'], 'tools')
                    self.assertFalse((out/'coverage.json').exists())
                    self.assertFalse(list(out.glob('*.png')))

    def test_published_428_walk_keeps_all_stable_pages_and_two_step_management_return(self):
        from unittest.mock import patch
        package = self.audit.PACKAGES[0]
        for fault, outcome in (
            ({}, None),
            ({'version': self.workbench_tag[1:]}, 'versionName'),
            ({'lose_tools': True}, 'Foreground window'),
            ({'fault': 'direct-home'}, 'No stable application route'),
            ({'fault': 'stuck-management'}, 'No stable application route'),
            ({'fault': 'wrong-menu-target'}, 'No stable application route'),
        ):
            with self.subTest(fault=fault), tempfile.TemporaryDirectory() as tmp, patch.multiple(
                self, unified_tag=self.warm_tag, unified_commit=self.warm_commit,
            ):
                out = Path(tmp)
                args = {'version': self.warm_tag[1:], **fault}
                if outcome:
                    with self.assertRaisesRegex(RuntimeError, outcome):
                        self.unified_walk(out, package, **args)
                    failed = json.loads((out/'failure.json').read_text())
                    self.assertEqual(failed['contract'], 'published-workbench-v2')
                    if 'lose_tools' in fault:
                        self.assertEqual(failed['target_route'], 'tools')
                    self.assertFalse((out/'coverage.json').exists())
                    self.assertFalse(list(out.glob('*.png')))
                    continue
                result = self.unified_walk(out, package, **args)
                self.assertEqual(result, json.loads((out/'coverage.json').read_text()))
                self.assertEqual(result['contract'], 'published-workbench-v2')
                self.assertEqual((result['baseline_tag'], result['baseline_commit']),
                                 (self.warm_tag, self.warm_commit))
                self.assertEqual(set(result['captured']), {
                    'first-launch-0', 'home-initial', 'management', 'sidebar-work', 'home-work',
                    'workspace', 'tasks-work', 'tools', 'settings-root'})
                self.assertEqual(result['routes']['management']['returned_to'], 'sidebar')
                self.assertEqual(result['routes']['management']['home_entry'], 'home')
                for name in ('workspace', 'tasks-work', 'tools', 'settings-root'):
                    visit = result['routes'][name]
                    via = 'management' if name in ('tools', 'settings-root') else 'sidebar'
                    self.assertEqual((visit['observed'], visit['entered_via'], visit['returned_via'],
                                      visit['returned_to']), (name, via, 'sidebar', 'home'))
                    self.assertEqual(hashlib.sha256((out/(name+'.png')).read_bytes()).hexdigest(),
                                     visit['png_sha256'])

    def test_428_has_frozen_scope_and_rejects_retired_or_partial_navigation(self):
        from unittest.mock import patch
        signed = self.audit.PACKAGES[0]
        with tempfile.TemporaryDirectory() as tmp:
            warm = self.audit.PublishedWarmWorkbenchTour(signed, Path(tmp))
            colder = self.audit.PublishedWorkbenchTour(signed, Path(tmp))
            with patch.dict(self.screens, self.workbench_427):
                obsolete = self.frame('workspace', signed)
                self.assertEqual(colder.route(obsolete), 'workspace')
                self.assertNotEqual(warm.route(obsolete), 'workspace')
            with patch.dict(self.screens, self.workbench_428):
                workspace = self.frame('workspace', signed)
                self.assertEqual(warm.route(workspace), 'workspace')
                self.assertNotEqual(colder.route(workspace), 'workspace')
                for screen, required in (
                    ('workspace', ('整个工作区 · 文件名或路径', '任务文件', '交付成果')),
                    ('tasks-work', ('待处理', '运行中', '定时', '历史')),
                    ('sidebar', ('会话首页', '项目与文件', '任务与自动化', '管理')),
                    ('management', ('能力与连接', '设置')),
                ):
                    for label in required:
                        with self.subTest(screen=screen, label=label):
                            tree = self.frame(screen, signed)
                            self.assertEqual(warm.route(tree), screen)
                            next(n for n in tree[0] if n.get('text') == label).set('enabled', 'false')
                            self.assertNotEqual(warm.route(tree), screen)
                for screen in ('sidebar', 'management'):
                    tree = self.frame(screen, signed, extra=[''])
                    tree[0][-1].set('content-desc', '旧入口\n人物手记')
                    tree[0][-1].set('enabled', 'false')
                    with self.assertRaisesRegex(RuntimeError, 'Retired library entry'):
                        warm.route(tree)

    def test_signed_workbench_rejects_missing_controls_and_disabled_retired_entries(self):
        from unittest.mock import patch
        package = self.audit.PACKAGES[0]
        with tempfile.TemporaryDirectory() as tmp, patch.dict(self.screens, self.workbench_427):
            tour = self.audit.PublishedWorkbenchTour(package, Path(tmp))
            for page in ('workspace', 'tasks-work', 'sidebar', 'management', 'settings-root'):
                tree = self.frame(page, package)
                self.assertEqual(tour.route(tree), page)
                for node in tree[0]:
                    node.set('visible-to-user', 'false')
                    self.assertNotEqual(tour.route(tree), page)
                    node.set('visible-to-user', 'true')
            for page in ('sidebar', 'management'):
                for field in ('text', 'content-desc'):
                    tree = self.frame(page, package, extra=[''])
                    tree[0][-1].set('enabled', 'false')
                    tree[0][-1].set(field, '旧入口\n人物手记')
                    with self.assertRaisesRegex(RuntimeError, 'Retired library entry'):
                        tour.route(tree)

    def test_capture_rechecks_same_page_acceptance_and_interactivity_after_pixels(self):
        from unittest.mock import Mock, patch
        for key in ('focused', 'clickable', 'scrollable', 'predicate'):
            with self.subTest(key=key), tempfile.TemporaryDirectory() as tmp, patch.object(self.audit.time, 'sleep'):
                tour = self.audit.Tour(self.package, Path(tmp))
                before = self.frame('tasks-work')
                after = self.frame('tasks-work')
                if key != 'predicate':
                    after[0][-1].set(key, 'true')
                tour.tree = Mock(side_effect=[before, before, after])
                tour.adb = Mock(return_value=self.png())
                with self.assertRaisesRegex(RuntimeError, 'Route changed'):
                    tour.capture('tasks-work', 'tasks-work',
                                 accept=lambda tree: key != 'predicate' or tree is before)
                self.assertFalse(tour.visited)
                self.assertFalse(list(Path(tmp).iterdir()))

    def test_workbench_requires_real_management_and_two_back_steps(self):
        for fault in ('direct-home', 'stuck-management', 'wrong-menu-target'):
            with self.subTest(fault=fault), tempfile.TemporaryDirectory() as tmp:
                out = Path(tmp)
                with self.assertRaisesRegex(RuntimeError, 'No stable application route'):
                    self.unified_walk(out, self.package, fault=fault)
                self.assertFalse((out/'coverage.json').exists())
                self.assertFalse(list(out.glob('*.png')))

    def test_full_tours_preserve_six_published_destinations_but_four_workbench_pages(self):
        for package, contract in zip(self.audit.PACKAGES, ('published-unified-v1', 'candidate-workbench-v3')):
            with self.subTest(package=package), tempfile.TemporaryDirectory() as tmp:
                routes = {'workspace', 'tasks-work', 'settings-root', 'tools'}
                if package == self.audit.PACKAGES[0]:
                    routes.update({'personas', 'diary'})
                out = Path(tmp)
                actual = self.unified_walk(out, package)
                self.assertEqual(actual, json.loads((out/'coverage.json').read_text()))
                self.assertEqual(actual['contract'], contract)
                expected = routes | {'home-initial', 'home-work', 'sidebar-work'}
                if package == self.audit.PACKAGES[0]:
                    expected.add('first-launch-0')
                    self.assertEqual(actual['baseline_tag'], self.unified_tag)
                    self.assertEqual(actual['runtime_manifests']['missing'], [])
                else:
                    expected.add('management')
                    self.assertEqual(actual['routes']['management']['returned_to'], 'sidebar')
                    self.assertEqual(actual['routes']['management']['home_entry'], 'home')
                    for route in routes:
                        source = 'management' if route in ('tools', 'settings-root') else 'sidebar'
                        self.assertEqual(actual['routes'][route]['entered_via'], source)
                        self.assertEqual(actual['routes'][route]['returned_via'], 'sidebar')
                self.assertEqual(set(actual['captured']), expected)
                for route in routes:
                    self.assertEqual(actual['routes'][route]['returned_to'], 'home')
                    self.assertEqual(actual['routes'][route]['observed'], route)
                    self.assertEqual((out/(route+'.png')).read_bytes(), self.png())

    def test_unified_release_requires_exact_published_tuple_and_actual_apk(self):
        from unittest.mock import patch
        tag, commit, digest = self.unified_tag, self.unified_commit, self.unified_digest
        package, debug = self.audit.PACKAGES
        with tempfile.TemporaryDirectory() as tmp, patch.object(self.audit.Tour, 'install') as install:
            out = Path(tmp)
            apk = out/'not-the-published.apk'
            apk.write_bytes(b'fixture')
            # Exact reviewed metadata reaches the byte check, not the install.
            with self.assertRaisesRegex(RuntimeError, 'APK SHA256'):
                self.audit.run(apk, package, out, digest, baseline_tag=tag, baseline_commit=commit)
            for pkg, label, source, sha, abi in (
                    (package, 'v0.12.0-777.426', commit, digest, None),
                    (package, tag, 'f'*40, digest, None),
                    (package, tag, commit, 'f'*64, None),
                    (package, tag, commit, digest, 'arm64-v8a'),
                    (package, 'v0.12.0-777.424', commit, digest, None),
                    (debug, tag, commit, digest, None)):
                with self.subTest(label=label, source=source, sha=sha, abi=abi, pkg=pkg), \
                        self.assertRaisesRegex(RuntimeError, 'Unreviewed release|candidate cannot'):
                    self.audit.run(apk, pkg, out, sha, optimized_abi=abi,
                                   baseline_tag=label, baseline_commit=source)
            install.assert_not_called()
            self.assertFalse((out/'coverage.json').exists())

    def test_second_unified_release_keeps_its_own_identity_and_six_pages(self):
        from unittest.mock import patch
        tag = 'v0.12.0-777.426'
        source = '459cefae19a4325a12046690dce47b7a37151f0b'
        digest = '3039d769bf89a735fb030a9f8424320098848f091a82f77937f6b8a54c613a7f'
        package = self.audit.PACKAGES[0]
        self.assertEqual(self.audit.UNIFIED_RELEASES.get(tag), (source, digest))
        with tempfile.TemporaryDirectory() as tmp, patch.object(self.audit.Tour, 'install') as install:
            out = Path(tmp)
            apk = out/'different.apk'
            apk.write_bytes(b'fixture')
            with self.assertRaisesRegex(RuntimeError, 'APK SHA256'):
                self.audit.run(apk, package, out, digest, baseline_tag=tag, baseline_commit=source)
            for label, commit, sha in ((self.unified_tag, source, digest),
                                       (tag, self.unified_commit, digest),
                                       (tag, source, self.unified_digest),
                                       ('v0.12.0-777.427', source, digest)):
                with self.subTest(label=label, commit=commit, sha=sha), self.assertRaisesRegex(
                        RuntimeError, 'Unreviewed release'):
                    self.audit.run(apk, package, out, sha, baseline_tag=label, baseline_commit=commit)
            install.assert_not_called()
            self.assertFalse((out/'coverage.json').exists())
        with tempfile.TemporaryDirectory() as tmp, patch.multiple(self, unified_tag=tag, unified_commit=source):
            actual = self.unified_walk(Path(tmp), package, version=tag.removeprefix('v'))
            self.assertEqual(actual['contract'], 'published-unified-v1')
            self.assertEqual((actual['baseline_tag'], actual['baseline_commit']), (tag, source))
            for route in ('workspace', 'tasks-work', 'tools', 'settings-root', 'personas', 'diary'):
                self.assertEqual(actual['routes'][route]['observed'], route)
                self.assertEqual(actual['routes'][route]['returned_to'], 'home')

    def test_unified_release_does_not_publish_a_failed_visit_or_wrong_version(self):
        for kwargs, error in (({'lose_tools': True}, 'Foreground window'),
                              ({'version': '0.12.0-777.424'}, 'versionName')):
            with self.subTest(kwargs=kwargs), tempfile.TemporaryDirectory() as tmp:
                out = Path(tmp)
                (out/'coverage.json').write_text('stale')
                with self.assertRaisesRegex(RuntimeError, error):
                    self.unified_walk(out, self.audit.PACKAGES[0], **kwargs)
                failure = json.loads((out/'failure.json').read_text())
                self.assertEqual(failure['contract'], 'published-unified-v1')
                if kwargs.get('lose_tools'):
                    self.assertEqual(failure['target_route'], 'tools')
                self.assertFalse((out/'coverage.json').exists())
                self.assertFalse(list(out.glob('*.png')))

    def test_package_and_installed_digest_must_be_the_tested_binary(self):
        from unittest.mock import Mock
        digest = 'a' * 64
        path = '/data/app/~~abc/fixture/base.apk'
        tour = self.audit.Tour(self.package, Path('.'))
        tour.user = '0'
        tour.adb = Mock(side_effect=[f'package:{path}\n'.encode(), f'{digest}  {path}\n'.encode()])
        self.assertEqual(tour.installed_path(digest), path)
        for answer in (b'', b'package:/other.apk\n', b'package:/data/app/a/base.apk\npackage:/data/app/b/base.apk\n'):
            tour.adb = Mock(return_value=answer)
            with self.assertRaises(RuntimeError):
                tour.installed_path(digest)
        tour.adb = Mock(side_effect=[f'package:{path}\n'.encode(), f'{"b"*64}  {path}\n'.encode()])
        with self.assertRaises(RuntimeError):
            tour.installed_path(digest)

    def legacy_walk(self, first_mode, out, *, stuck=False, version='0.12.0-777.424',
                    abis='arm64-v8a', lose_tools=False):
        from unittest.mock import patch
        from zipfile import ZipFile

        package = self.audit.PACKAGES[0]
        apk = out / 'formal.apk'
        with ZipFile(apk, 'w') as archive:
            for runtime in ('git', 'node', 'python'):
                archive.writestr(f'assets/runtime/{runtime}/arm64-v8a/libraries.tsv', b'fixture')
            archive.writestr('assets/runtime/git/x86_64/libraries.tsv.bak', b'not a manifest')
        digest = hashlib.sha256(apk.read_bytes()).hexdigest()
        tag = 'v0.12.0-777.424'
        sha = '15437765368eecfbdbee7d9e372a74195efff0e4'
        mode, screen = first_mode, 'intro'
        frames = {
            'intro': ['我之前用过'],
            'home-work': ['打开侧栏', '新建会话', '对话操作', '团队'],
            'home-chat': ['打开侧栏', '新建会话', '对话操作', '未选择角色'],
            'sidebar-work': ['聊天', '工作', '设置', '工作区文件', '定时任务', '能力中心'],
            'sidebar-chat': ['聊天', '工作', '设置', '人设图集', '群聊', '人物手记', '定时互动'],
            'tasks-chat': ['返回', '定时互动', '事件'],
        }
        targets = {'工作区文件': 'workspace', '定时任务': 'tasks-work', '设置': 'settings-root',
                   '能力中心': 'tools', '人设图集': 'personas', '人物手记': 'diary', '定时互动': 'tasks-chat'}

        def frame():
            if screen == 'tools' and lose_tools:
                return self.frame('tools', 'foreign.launcher', extra=['private foreign text'])
            if screen == 'home':
                with patch.dict(self.screens, {'home': frames['home-' + mode]}):
                    return self.frame('home', package)
            return self.frame('sidebar-' + mode if screen == 'sidebar' else screen, package)

        def adb(*args):
            nonlocal screen, mode
            if 'tap' in args:
                row = (int(args[-1]) - 30) // 50
                if screen == 'intro':
                    screen = 'home'
                elif screen == 'home':
                    screen = 'sidebar'
                else:
                    self.assertEqual(screen, 'sidebar')
                    key = frames['sidebar-' + mode][row]
                    if key in ('聊天', '工作'):
                        if not stuck:
                            mode = 'work' if key == '工作' else 'chat'
                    else:
                        screen = targets[key]
            elif 'keyevent' in args:
                # A compact drawer reopens when a drawer-origin feature closes.
                screen = 'home' if screen == 'sidebar' else 'sidebar'
            elif 'screencap' in args:
                return self.png()
            elif 'force-stop' not in args:
                self.fail(args)
            return b''

        with patch.dict(self.screens, frames), \
                patch.dict(self.audit.LEGACY_RELEASES, {tag: (sha, digest)}), \
                patch.object(self.audit.Tour, 'install', return_value={'version': version, 'abis': abis}), \
                patch.object(self.audit.Tour, 'launch'), patch.object(self.audit.Tour, 'adb', side_effect=adb), \
                patch.object(self.audit.Tour, 'tree', side_effect=frame), patch.object(self.audit.time, 'sleep'), \
                patch.object(self.audit.time, 'monotonic', side_effect=range(1000)):
            return self.audit.run(apk, package, out, digest, baseline_tag=tag, baseline_commit=sha)

    def test_legacy_release_walks_both_drawers_from_either_default(self):
        for mode in ('work', 'chat'):
            with self.subTest(mode=mode), tempfile.TemporaryDirectory() as tmp:
                out = Path(tmp)
                result = self.legacy_walk(mode, out)
                self.assertEqual(result, json.loads((out/'coverage.json').read_text()))
                self.assertEqual(result['baseline_tag'], 'v0.12.0-777.424')
                self.assertEqual(result['contract'], 'published-dual-v1')
                self.assertIn('first-launch-0', result['captured'])
                for side in ('work', 'chat'):
                    for name in ('home', 'sidebar'):
                        self.assertEqual(result['routes'][name + '-' + side]['observed'], name)
                for route in self.audit.LEGACY_PAGES:
                    self.assertEqual(result['routes'][route]['observed'], route)
                    self.assertEqual(result['routes'][route]['returned_to'], 'home')

    def test_legacy_foreground_failure_keeps_target_and_reports_only_manifest_evidence(self):
        for first_abi in ('x86_64', 'arm64-v8a'):
            with self.subTest(first_abi=first_abi), tempfile.TemporaryDirectory() as tmp:
                out = Path(tmp)
                abis = 'x86_64,arm64-v8a' if first_abi == 'x86_64' else 'arm64-v8a,x86_64'
                with self.assertRaisesRegex(RuntimeError, 'Foreground window') as caught:
                    self.legacy_walk('work', out, abis=abis, lose_tools=True)
                receipt = json.loads((out/'failure.json').read_text())
                self.assertEqual(receipt['target_route'], 'tools')
                probe = receipt['runtime_manifests']
                self.assertEqual(probe['device_choice'], first_abi)
                self.assertEqual(probe['packaged'], {k: ['arm64-v8a'] for k in ('git', 'node', 'python')})
                self.assertEqual(probe['missing'], [
                    f'assets/runtime/{k}/x86_64/libraries.tsv' for k in ('git', 'node', 'python')
                ] if first_abi == 'x86_64' else [])
                self.assertIn('tools', ' '.join(caught.exception.__notes__))
                self.assertNotIn('private foreign text', json.dumps(receipt))
                self.assertFalse((out/'coverage.json').exists())
                self.assertFalse(list(out.glob('*.png')))

    def test_release_rejects_mixed_drawers_and_candidate_cannot_use_legacy_home(self):
        from unittest.mock import patch
        package = self.audit.PACKAGES[0]
        tour = self.audit.LegacyReleaseTour(package, Path('.'))
        with patch.dict(self.screens, {
            'wrong': ['聊天', '工作', '设置', '人设图集', '群聊', '人物手记', '定时互动', '工作区文件'],
            'home': ['打开侧栏', '新建会话', '对话操作', '未选择角色'],
            'partial': ['返回', '定时互动'],
        }):
            self.assertIsNone(tour.route(self.frame('wrong', package)))
            self.assertIsNone(tour.route(self.frame('partial', package)))
            self.assertEqual(tour.route(self.frame('home', package)), 'home')
            with patch.dict(self.candidate, {'home': self.screens['home']}):
                self.assertIsNone(self.audit.identify(self.frame('home'), self.package))
            tour.mode = 'work'
            self.assertIsNone(tour.route(self.frame('home', package)))
            with self.assertRaises(RuntimeError):
                tour.route(self.frame('home', 'launcher'))

    def test_no_success_if_old_tab_does_not_change_or_installed_version_differs(self):
        for kwargs in ({'stuck': True}, {'version': '0.12.0-777.423'}):
            with self.subTest(kwargs=kwargs), tempfile.TemporaryDirectory() as tmp:
                out = Path(tmp)
                (out/'coverage.json').write_text('stale')
                with self.assertRaises(RuntimeError):
                    self.legacy_walk('chat', out, **kwargs)
                self.assertTrue((out/'failure.json').is_file())
                self.assertFalse((out/'coverage.json').exists())
                self.assertFalse(list(out.glob('*.png')))

    def test_release_contract_never_degrades_candidate_or_accepts_unreviewed_identity(self):
        from unittest.mock import patch
        main = '15437765368eecfbdbee7d9e372a74195efff0e4'
        tag = 'v0.12.0-777.424'
        package, debug = self.audit.PACKAGES
        self.assertEqual(self.audit.LEGACY_RELEASES[tag][0], main)
        with tempfile.TemporaryDirectory() as tmp, patch.object(self.audit.Tour, 'install') as install:
            out = Path(tmp)
            apk = out/'synthetic.apk'
            apk.write_bytes(b'synthetic')
            digest = hashlib.sha256(apk.read_bytes()).hexdigest()
            for pkg, label, commit in ((package, tag, main), (package, None, None)):
                with self.assertRaises(RuntimeError):
                    self.audit.run(apk, pkg, out, digest, baseline_tag=label, baseline_commit=commit)
            with patch.dict(self.audit.LEGACY_RELEASES, {tag: (main, digest)}):
                for pkg, label, commit in ((debug, tag, main), (package, tag, 'f'*40),
                                           (package, 'v0.12.0-777.999', main)):
                    with self.assertRaises(RuntimeError):
                        self.audit.run(apk, pkg, out, digest, baseline_tag=label, baseline_commit=commit)
            install.assert_not_called()
            self.assertFalse((out/'coverage.json').exists())

    def optimized_fixture(self, out, *, badging='', serial='emulator-5554', abi='x86_64',
                          wrong_session=False, active_after_stop=False, changed=False, trail=False, digest=None, build_tree='a'*40):
        from unittest.mock import patch
        from types import SimpleNamespace
        from itertools import count
        import xml.etree.ElementTree as ET
        apk = out/'app-optimized.apk'
        apk.write_bytes(b'not a real APK')
        sha = hashlib.sha256(apk.read_bytes()).hexdigest()
        state = SimpleNamespace(screen='home', title='QA777B', starts=0, stops=0)
        path = '/data/app/~~abc/fixture/base.apk'
        commands = self.fixture_commands = []
        def shell(argv, **kwargs):
            commands.append(argv)
            rc = 0
            if argv[0] == 'git':
                body = 'a'*40
            elif argv[0] == 'aapt2':
                body = f"package: name='{self.package}' versionCode='1'\nnative-code: 'x86_64'\n" + badging
            else:
                self.assertEqual(argv[:3], ['adb', '-s', 'emulator-5554'])
                cmd = argv[3:]
                if cmd[0] == 'install':
                    body = 'Success'
                elif 'getprop' in cmd:
                    body = '36' if cmd[-1].endswith('sdk') else 'x86_64'
                elif 'dumpsys' in cmd:
                    body = 'versionName=mock\nprimaryCpuAbi=x86_64'
                elif 'path' in cmd:
                    body = 'package:' + path
                elif 'sha256sum' in cmd:
                    body = ('0'*64 if changed and state.starts else sha) + '  ' + path
                elif 'resolve-activity' in cmd:
                    body = self.package + '/.MainActivity'
                elif 'get-current-user' in cmd:
                    body = '0'
                elif 'grant' in cmd or 'dump' in cmd or 'rm' in cmd:
                    body = ''
                elif 'force-stop' in cmd:
                    state.stops += 1
                    body = ''
                elif 'pidof' in cmd:
                    body, rc = ('345', 0) if active_after_stop else ('', 1)
                elif 'start' in cmd:
                    state.starts += 1
                    if state.starts == 2 and wrong_session:
                        state.title = 'QA777A'
                    body = 'Status: ok'
                elif 'cat' in cmd:
                    root = self.trail_frame(state.screen) if trail else self.frame(state.screen)
                    if state.screen == 'home':
                        if trail:
                            menu = next(node for node in root[0] if node.get('content-desc') ==
                                        self.audit.STRINGS['app_open_navigation'])
                            _, top, _, bottom = self.audit.bounds(menu)
                            header_bounds = f'[120,{top}][220,{bottom}]'
                        else:
                            header_bounds = '[120,8][220,46]'
                        ET.SubElement(root[0], 'node', package=self.package, text=state.title, bounds=header_bounds)
                        # The other title in transcript text is not a valid header match.
                        ET.SubElement(root[0], 'node', package=self.package, text='QA777B', bounds='[20,350][215,380]')
                    elif state.screen in ('sidebar', 'history'):
                        for title, top in [('QA777A', 330), ('QA777B', 410)]:
                            ET.SubElement(root[0], 'node', package=self.package, text=title,
                                          clickable='true', bounds=f'[10,{top}][200,{top+60}]')
                    body = ET.tostring(root)
                elif 'screencap' in cmd:
                    body = self.png()
                elif 'tap' in cmd:
                    y = int(cmd[-1])
                    if state.screen == 'home':
                        state.screen = ('workspace' if y == 52 else 'history') if trail else 'sidebar'
                    elif y == 80:
                        state.screen = 'workspace'
                    else:
                        state.title = {360: 'QA777A', 440: 'QA777B'}[y]
                        state.screen = 'home'
                    body = ''
                elif 'keyevent' in cmd:
                    state.screen = 'home'
                    body = ''
                else:
                    self.fail(cmd)
            value = body if kwargs.get('text') or isinstance(body, bytes) else body.encode()
            return subprocess.CompletedProcess(argv, rc, value, '' if kwargs.get('text') else b'')
        with patch.object(self.audit.subprocess, 'run', side_effect=shell), \
                patch.object(self.audit.time, 'monotonic', side_effect=count()), \
                patch.object(self.audit.time, 'sleep'):
            result = self.audit.run(apk, self.package, out, digest or sha, optimized_abi=abi,
                                    serial=serial, build_tree=build_tree, trail_candidate=trail)
        return result, state, commands

    def test_optimized_trail_uses_history_and_project_anchor_without_looser_preflight(self):
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp)
            result, state, commands = self.optimized_fixture(out, trail=True)
            self.assertEqual(result['contract'], 'optimized-trail-restart-v1')
            self.assertEqual(result['routes']['workspace']['returned_to'], 'home')
            self.assertEqual(result['routes']['optimized-reopened']['session'], 'QA777B')
            self.assertEqual(state.stops, 2)
            self.assertEqual(state.starts, 2)
            self.assertTrue(any(argv[-3:] == ['tap','157','52'] for argv in commands))
        for invalid in (dict(changed=True), dict(wrong_session=True), dict(badging='application-debuggable')):
            with self.subTest(invalid=invalid), tempfile.TemporaryDirectory() as tmp:
                out = Path(tmp)
                with self.assertRaises(RuntimeError):
                    self.optimized_fixture(out, trail=True, **invalid)
                self.assertFalse((out/'coverage.json').exists())

    def test_optimized_artifact_preflight_rejects_wrong_build_before_install(self):
        for invalid in (dict(digest='0'*64), dict(serial=''), dict(build_tree='b'*40), dict(abi='arm64-v8a'),
                        dict(badging='application-debuggable')):
            with tempfile.TemporaryDirectory() as tmp:
                out = Path(tmp)
                with self.assertRaises(RuntimeError):
                    self.optimized_fixture(out, **invalid)
                self.assertFalse(any('install' in c for c in self.fixture_commands))
                self.assertFalse((out/'coverage.json').exists())

    def test_optimized_switch_reopen_and_same_binary_are_all_required(self):
        with tempfile.TemporaryDirectory() as tmp:
            result, state, commands = self.optimized_fixture(Path(tmp))
            self.assertEqual((state.starts, state.stops), (2, 2))
            self.assertEqual(result['routes']['optimized-reopened']['session'], 'QA777B')
            self.assertEqual(result['routes']['optimized-session-a']['session'], 'QA777A')
            self.assertEqual(result['routes']['optimized-session-b']['session'], 'QA777B')
            self.assertEqual(result['routes']['workspace']['returned_to'], 'home')
            self.assertEqual(sum('install' in cmd for cmd in commands), 1)
            self.assertGreaterEqual(sum('sha256sum' in cmd for cmd in commands), 2)
            self.assertEqual(result['abi'], 'x86_64')
        for bad in (dict(wrong_session=True), dict(active_after_stop=True), dict(changed=True)):
            with tempfile.TemporaryDirectory() as tmp:
                out = Path(tmp)
                with self.assertRaises(RuntimeError):
                    self.optimized_fixture(out, **bad)
                self.assertFalse((out/'coverage.json').exists())
                self.assertTrue((out/'failure.json').exists())

    def test_failed_return_invalidates_previous_complete_coverage(self):
        from unittest.mock import patch
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp)
            apk = out / 'test.apk'
            apk.write_bytes(b'fixture')
            (out/'coverage.json').write_text('{"captured":["stale"]}')
            with patch.object(self.audit.Tour, 'install', return_value={}), \
                    patch.object(self.audit.Tour, 'walk', side_effect=RuntimeError('wrong page')):
                with self.assertRaisesRegex(RuntimeError, 'wrong page'):
                    self.audit.run(apk, self.package, out)
            self.assertFalse((out/'coverage.json').exists())
            self.assertFalse(list(out.glob('*.png')))
            self.assertTrue((out/'failure.json').exists())


PNG = PageEvidenceTest.png()
DIGEST = hashlib.sha256(PNG).hexdigest()
NAME = "com.labteto.dshmobile.ui.audit.MainPagesAuditTourTest"
METHOD = "allMainRoutesKeepTheirRealNavigationAndNativeAppearance"


def reported(name="main-skills.png", method=METHOD, digest=DIGEST):
    start = f"INSTRUMENTATION_STATUS: class={NAME}\nINSTRUMENTATION_STATUS: test={method}\n"
    return (start + "INSTRUMENTATION_STATUS_CODE: 1\n"
            f"INSTRUMENTATION_STATUS: ui_frame={name} {digest}\nINSTRUMENTATION_STATUS_CODE: 2\n"
            + start + "INSTRUMENTATION_STATUS_CODE: 0\n")


class ComponentEvidenceTest(unittest.TestCase):
    def test_current_test_and_transferred_png_must_agree(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            required = {"main-skills.png": (NAME, METHOD)}
            with self.assertRaises((ValueError, FileNotFoundError)):
                check_frames(root, {NAME: reported()}, required)
            (root/"main-skills.png").write_bytes(PNG)
            result = check_frames(root, {NAME: reported()}, required)
            self.assertEqual(result["main-skills.png"], {"class": NAME, "method": METHOD, "sha256": DIGEST})
            # A matching old file, duplicate capture, wrong method, wrong phase, changed
            # bytes or a failed test must never satisfy this head's coverage receipt.
            for output in ({}, {NAME: ""}, {NAME: reported(method="another")},
                           {NAME: reported(digest="0"*64)}, {"another": reported()},
                           {NAME: reported() + reported()}, {NAME: reported(name="main-connectors.png")},
                           {NAME: reported().replace("STATUS_CODE: 0", "STATUS_CODE: -2")},
                           {NAME: reported().replace("STATUS_CODE: 2", "STATUS_CODE: 1")},
                           {NAME: reported().replace("STATUS_CODE: 1", "STATUS_CODE: 2")}):
                with self.subTest(output=output), self.assertRaises(ValueError):
                    check_frames(root, output, required)
            for broken in (b"", PNG[:-2], b"not a screenshot"):
                (root/"main-skills.png").write_bytes(broken)
                raw = reported(digest=hashlib.sha256(broken).hexdigest())
                with self.assertRaises((ValueError, RuntimeError)):
                    check_frames(root, {NAME: raw}, required)

    def test_original_parameterized_scenes_keep_decimal_pixel_names(self):
        settings = "com.labteto.dshmobile.ui.audit.SettingsPageAuditTest"
        content = "com.labteto.dshmobile.ui.audit.ContentPagesAuditTest"
        cases = {
            settings: ("render[ROOT-MATTE_BLACK-2-320dp]", "render[MODELS-LIGHT-1-390dp]"),
            content: ("content[task-content-SYSTEM-2-320dp]",),
        }
        required = expected_frames(cases)
        self.assertEqual(required["settings-ROOT-MATTE_BLACK-2.0-320.png"], (settings, cases[settings][0]))
        self.assertEqual(required["settings-MODELS-LIGHT-1.0-390.png"], (settings, cases[settings][1]))
        self.assertEqual(required["sample-task-content-SYSTEM-2.0-320.png"], (content, cases[content][0]))
        for item in ("main-skills.png", "main-connectors.png", "main-tools-discover.png", "main-workspace.png"):
            self.assertEqual(required[item], (NAME, METHOD))

    def test_keyboard_claims_require_matching_measured_insets_for_that_frame(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            for suffix, state in (("keyboard", "visible"), ("keyboard-dismissed", "hidden")):
                frame = f"main-task-editor-{suffix}.png"
                (root / frame).write_bytes(PNG)
                required = {frame: (NAME, METHOD)}
                base = reported(frame)
                def measured(value):
                    return base.replace("INSTRUMENTATION_STATUS_CODE: 2",
                        "INSTRUMENTATION_STATUS: ui_ime=" + value + "\nINSTRUMENTATION_STATUS_CODE: 2")
                for bad in (base, measured("hidden" if state == "visible" else "visible"),
                            measured("visible:0"), measured("hidden:551")):
                    with self.subTest(frame=frame, output=bad), self.assertRaises(ValueError):
                        check_frames(root, {NAME: bad}, required)
                value = "visible:882" if state == "visible" else "hidden:0"
                result = check_frames(root, {NAME: measured(value)}, required)
                self.assertEqual(result[frame]["ime"], value)

    def test_every_required_frame_has_one_selected_instrumented_owner(self):
        # Inspect the real job list without executing its adb entry point.
        import ast
        import runpy
        tool = Path(__file__).resolve()
        runner = runpy.run_path(str(tool.parents[1] / "ci" / "run_prebuilt_android_tests.py"))
        selected = ast.parse(tool.with_name("run-native-ui-audit.py").read_text())
        classes = next(ast.literal_eval(node.value) for node in selected.body
                       if isinstance(node, ast.Assign)
                       and any(getattr(target, "id", None) == "CLASSES" for target in node.targets))
        journeys = runner["JOURNEY_METHODS"]
        for frame, (suite, method) in expected_frames(journeys).items():
            with self.subTest(frame=frame):
                self.assertEqual(classes.count(suite), 1)
                self.assertEqual(journeys[suite].count(method), 1)


if __name__=='__main__':
    unittest.main()
