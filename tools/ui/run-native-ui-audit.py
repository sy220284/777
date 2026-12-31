#!/usr/bin/env python3
"""Run native UI checks and preserve playable videos of every interaction journey."""
from html import escape
from pathlib import Path
import json,os,re,shutil,subprocess,sys,tempfile,urllib.request
from device_video import DeviceVideoRecorder, normal_animation_scales
from component_evidence import check_frames, expected_frames

ROOT=Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'tools/ci'))
from run_prebuilt_android_tests import APK_FILES, JOURNEY_METHODS, PERFORMANCE, file_sha256, parse_results, performance_samples, verify_apks
OUT=ROOT/'app/build/outputs/ui-audit';OUT.mkdir(parents=True,exist_ok=True)
VIDEOS=OUT/'videos';VIDEOS.mkdir(exist_ok=True)
CLASSES=[
 'com.labteto.dshmobile.local.BundledCliAndroidTest',
 'com.labteto.dshmobile.local.BundledRuntimeUpgradeCleanupTest',
 'com.labteto.dshmobile.local.BundledNodeRuntimeTest',
 'com.labteto.dshmobile.local.BundledGitRuntimeTest',
 'com.labteto.dshmobile.local.BundledPythonRuntimeTest',
 'com.shenyan.designsystem.components.ShenyanAtlasInteractionTest',
 'com.labteto.dshmobile.ui.screens.local.ShenyanAtlasClosureTest',
 'com.shenyan.designsystem.components.SyLiquidRefractionAndroidTest',
 'com.shenyan.designsystem.components.ShenyanAtlasVisualCaptureTest',
 'com.labteto.dshmobile.ui.screens.local.DeviceScrollFrameAndMemoryTest',
 'com.labteto.dshmobile.local.DevicePerformanceBaselineTest',
 'com.shenyan.designsystem.components.MobileActionReadabilityTest',
 'com.labteto.dshmobile.ui.screens.local.WorkspaceBrowseLayoutTest',
 'com.labteto.dshmobile.ui.screens.local.WorkspacePreviewTargetUiTest',
 'com.labteto.dshmobile.ui.screens.local.WorkArtifactTransferUiTest',
 'com.labteto.dshmobile.ui.screens.tasks.TaskBoardInteractionTest',
 'com.labteto.dshmobile.ui.screens.local.LocalWorkEvidenceSheetTest',
 'com.labteto.dshmobile.ui.screens.local.LocalTranscriptPagingAndroidTest',
 'com.labteto.dshmobile.ui.screens.local.WorkReplyTimelineVisualTest',
 'com.labteto.dshmobile.ui.screens.local.LocalReplyCompositionVisualTest',
 'com.labteto.dshmobile.ui.screens.local.WorkspaceProjectActionsUiTest',
 'com.labteto.dshmobile.ui.screens.local.WorkspaceDirectoryLocationUiTest',
 'com.labteto.dshmobile.ui.screens.local.WorkspaceReadingBandUiTest',
 'com.labteto.dshmobile.ui.screens.local.WorkspaceBrowserScopeUiTest',
 'com.labteto.dshmobile.ui.screens.local.WorkspaceFileOriginUiTest',
 'com.labteto.dshmobile.ui.screens.local.WorkspaceGitScopeUiTest',
 'com.labteto.dshmobile.ui.screens.tools.GitHubRepositoryBrowserTest',
 'com.labteto.dshmobile.ui.screens.settings.DiagnosticReviewDialogTest',
 'com.labteto.dshmobile.ui.screens.settings.SettingsRowIconVisualTest',
 'com.labteto.dshmobile.ui.screens.local.WorkspaceFileReadRaceTest',
 'com.labteto.dshmobile.ui.screens.local.UiPolishInteractionRegressionTest',
 'com.labteto.dshmobile.ui.screens.local.LocalWorkspaceShareSelectionUiTest',
 'com.labteto.dshmobile.ui.audit.SettingsPageAuditTest',
 'com.labteto.dshmobile.ui.screens.settings.SettingsSearchUiTest',
 'com.labteto.dshmobile.ui.screens.settings.SettingsNavigationStateRestorationTest',
 'com.labteto.dshmobile.ui.audit.MainPagesAuditTourTest',
 'com.labteto.dshmobile.ui.audit.ContentPagesAuditTest',
 'com.labteto.dshmobile.local.model.chatgpt.ChatGptAuthRecoveryAndroidTest',
 'com.labteto.dshmobile.local.runtime.LocalRuntimeKernelAndroidTest',
 'com.labteto.dshmobile.ui.screens.local.LocalColdStartupRegressionTest',
 'com.labteto.dshmobile.ui.screens.local.TrailActiveThemeAndroidTest',
 'com.labteto.dshmobile.ui.screens.local.TrailShellChromeAndroidTest',
 'com.labteto.dshmobile.ui.screens.local.TrailTaskOriginAndroidTest',
 'com.labteto.dshmobile.ui.screens.local.LocalTrailMotionInteractionTest',
 'com.labteto.dshmobile.ui.SidebarSystemBackRegressionTest',
 'com.labteto.dshmobile.ui.screens.local.V6SeamlessNavigationInteractionTest',
 'com.labteto.dshmobile.ui.screens.settings.LocalSessionBackupScopeAndroidTest',
 'com.labteto.dshmobile.ui.screens.tasks.AutomationArchiveScreenTest',
 'com.labteto.dshmobile.ui.screens.tasks.TaskEmptyStateLayoutTest',
 'com.labteto.dshmobile.automation.AutomationDispatchEndToEndAndroidTest',
 'com.labteto.dshmobile.local.work.LocalRecursiveSubagentRunnerAndroidTest',
 'com.labteto.dshmobile.ui.screens.local.LibraryNavigationInteractionTest',
 'com.labteto.dshmobile.ui.screens.local.RetiredLibraryCompatibilityAndroidTest',
 'com.labteto.dshmobile.ui.screens.local.MediaImageDetailInteractionTest',
 'com.labteto.dshmobile.ui.screens.local.V6EditingSheetReachabilityTest',
 # Legacy scene fixture only; no retired chat entry or model request.
 'com.labteto.dshmobile.local.chat.ChatExpressionFreedomDeviceTest',
 'com.labteto.dshmobile.ui.screens.local.LocalSessionEntryRegressionTest',
 'com.labteto.dshmobile.ui.screens.local.LocalSessionDraftPersistenceAndroidTest',
 'com.labteto.dshmobile.ui.screens.local.LocalAttachmentSelectionRegressionTest',
 'com.labteto.dshmobile.ui.screens.local.LocalSessionDrawerDialogTest',
 'com.labteto.dshmobile.ui.screens.local.LocalDrawerEntryVisibilityRegressionTest',
 'com.labteto.dshmobile.ui.screens.local.LocalSessionDrawerRapidInteractionTest',
 'com.labteto.dshmobile.ui.screens.local.ArchivedSessionReaderAndroidTest',
 'com.labteto.dshmobile.local.session.SqliteRestoreCompatibilityAndroidTest',
 'com.labteto.dshmobile.ui.screens.local.FirstLaunchOnboardingTest',
 'com.labteto.dshmobile.ui.screens.local.NativeV6DocumentModalHostTest',
 'com.labteto.dshmobile.ui.screens.local.LocalWorkProjectsSheetUiTest',
 'com.labteto.dshmobile.ui.screens.local.NativeV6DocumentGenerationDialogTest',
 'com.labteto.dshmobile.ui.screens.tools.McpServiceStateTest',
 'com.labteto.dshmobile.ui.screens.settings.SettingsSearchJourneyTest',
 'com.labteto.dshmobile.ui.screens.local.MediaStudioCompactLayoutTest',
 'com.labteto.dshmobile.ui.screens.tools.TrailCapabilitiesPresentationTest',
 'com.labteto.dshmobile.ui.screens.settings.UsageCalculationPageTest',
 'com.labteto.dshmobile.ui.screens.local.LocalConversationComposerRegressionTest',
 'com.labteto.dshmobile.ui.screens.local.LocalAgentTeamUiRegressionTest',
 'com.labteto.dshmobile.ui.screens.local.WorkBackgroundReplyAndroidTest',
 'com.labteto.dshmobile.ui.screens.local.LocalWorkToolDisclosureAndroidTest',
 'com.labteto.dshmobile.ui.screens.settings.PermissionSetupFlowAndroidTest',
 'com.labteto.dshmobile.ui.screens.local.TaskSourceReturnAndroidTest',
 'com.labteto.dshmobile.notify.NotificationRoutingAndroidTest',
]
summary=[]

def write_index():
 rows=[]
 for entry in summary:
  clips=entry.get('video',{}).get('clips',[])
  links=' '.join(f'<a href="{escape(entry["phase"])}'+'/'+escape(clip['file'])+'">第 '+str(i)+' 段</a>' for i,clip in enumerate(clips,1))
  rows.append('<tr><td>'+escape(entry['phase'])+'</td><td>'+('通过' if entry['passed'] else '失败')+'</td><td>'+links+'</td></tr>')
 (VIDEOS/'index.html').write_text('''<!doctype html><html lang="zh-CN"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>777 原生 UI 自动巡检录屏</title><style>body{font:16px system-ui;max-width:1100px;margin:36px auto;padding:0 18px}table{width:100%;border-collapse:collapse;word-break:break-word}td,th{padding:12px;border-bottom:1px solid #ddd;text-align:left}a{margin-right:16px}p{color:#555}</style><h1>777 模拟器 UI 巡检视频</h1><p>按真实测试用例或页面走查分组。时长超过 Android 单段录制上限时自动分段，按序播放即可。详细结果在上一级 execution.json；每组录像目录提供 manifest.json。</p><table><thead><tr><th>页面/交互流程</th><th>结果</th><th>视频</th></tr></thead><tbody>'''+''.join(rows)+'''</tbody></table></html>''',encoding='utf-8')

def phase(name,fn,record=False):
 print('UI audit phase:',name,flush=True)
 video=DeviceVideoRecorder(VIDEOS/name,name) if record else None
 result=None;failure=None;receipt=None
 try:
  if video:video.start()
  result=fn()
 except Exception as exc:
  failure=str(exc)
 finally:
  if video:
   try:receipt=video.stop()
   except Exception as error:
    manifest=VIDEOS/name/'manifest.json'
    if manifest.exists():receipt=json.loads(manifest.read_text(encoding='utf-8'))
    failure=(failure+'\n' if failure else '')+'录屏失败：'+str(error)
  entry={'phase':name,'passed':failure is None}
  if failure:entry['error']=failure;print('UI audit failure:',name,failure,flush=True)
  else:entry['result']=result
  if receipt:entry['video']=receipt
  summary.append(entry)
  (OUT/'execution.json').write_text(json.dumps(summary,ensure_ascii=False,indent=2),encoding='utf-8')
  write_index()

def checked(argv,timeout=180):
 p=subprocess.run(argv,cwd=ROOT,text=True,capture_output=True,timeout=timeout)
 if p.returncode:raise RuntimeError(f'{argv}: {p.stdout[-2000:]}\n{p.stderr[-2000:]}')
 return p.stdout

# Build failures stop here: no stale APK can satisfy this head's verification.
apk_root=ROOT/'app/build/outputs/apk'
if os.environ.get('DSH_NATIVE_UI_PREBUILT_APKS') == '1':
 verified=verify_apks(apk_root)
 print('Verified Android device-test APKs against workflow build manifest',flush=True)
else:
 subprocess.run(['./gradlew','--max-workers=2',':app:assembleDebug',':app:assembleDebugAndroidTest','--stacktrace','--console=plain'],cwd=ROOT,check=True)
 verified={apk_root/name:file_sha256(apk_root/name) for name in APK_FILES}
debug,test=verified
tested_apks={str(path.relative_to(ROOT)):digest for path,digest in verified.items()}
(OUT/'tested-apks.json').write_text(json.dumps(tested_apks,indent=2),encoding='utf-8')
for apk in (debug,test):checked(['adb','install','--no-streaming','-r',str(apk)])

performance_outputs={}
frame_outputs={}
for name in CLASSES:
 def run_class(name=name):
  p=subprocess.run(['adb','shell','-n','am','instrument','-w','-r','-e','class',name,
    'com.sy220284.dshmobile.debug.test/androidx.test.runner.AndroidJUnitRunner'],cwd=ROOT,text=True,capture_output=True,timeout=1800 if name.endswith('SettingsPageAuditTest') else 1200 if name.endswith('ContentPagesAuditTest') else 600)
  text=p.stdout+'\n'+p.stderr
  (OUT/(name.rsplit('.',1)[1]+'.txt')).write_text(text)
  if p.returncode:raise RuntimeError('Android instrumentation failed: '+text[-5000:])
  cases=parse_results(text,[name])
  if "INSTRUMENTATION_STATUS: ui_frame=" in text:frame_outputs[name]=text
  if name in PERFORMANCE:performance_outputs[name]=text
  return {'class':name,'tests':len(cases),'methods':[method for _,method,_,_ in cases]}
 def run_at_selected_scale(run=run_class,name=name):
  motion_scope = {
   "com.labteto.dshmobile.ui.screens.local.LocalTrailMotionInteractionTest": "compose-controls-and-injected-back-progress",
   "com.labteto.dshmobile.ui.screens.local.TrailTaskOriginAndroidTest": "native-task-row-detail-focus-return",
  }.get(name)
  if not motion_scope:
   return run()
  with normal_animation_scales(checked) as scales:
   return {**run(), 'android_animation_scales': scales, 'motion_scope': motion_scope}
 phase(name.rsplit('.',1)[1],run_at_selected_scale,record=True)
 # Bundled CLI startup is a prerequisite for every subsequent Work/Agent UI
 # journey. If its real Android smoke fails, preserve its video and manifest,
 # then stop before repeating half an hour of unrelated UI steps. A green run
 # still executes the entire original audit and baseline comparison.
 if name.endswith('BundledCliAndroidTest') and not summary[-1]['passed']:
  # Capture the Android crash buffer before the emulator stops. It can reveal
  # the exact syscall and seccomp action behind a native SIGSYS failure.
  target=OUT/'BundledCliAndroidTest-crash-logcat.txt'
  try:
   captured=subprocess.run(['adb','logcat','-d','-b','crash','-t','1200'],
     cwd=ROOT,text=True,capture_output=True,timeout=20)
   target.write_text('adb exit code: '+str(captured.returncode)+'\n'+
     captured.stdout+'\n'+captured.stderr,encoding='utf-8')
  except subprocess.TimeoutExpired as failure:
   target.write_text('Android crash buffer retrieval timed out: '+str(failure),encoding='utf-8')
  print('关键运行时设备验收失败，已保存日志、崩溃缓冲区与录屏，终止本次无效的后续巡检',flush=True)
  sys.exit(1)

def check_performance():
 # Coverage is separate from functional success and is not a latency threshold.
 try:
  def prop(key):
   return checked(['adb','shell','-n','getprop',key]).strip()
  api=prop('ro.build.version.sdk')
  abi,model=prop('ro.product.cpu.abi'),prop('ro.product.model')
  if not abi or not model:raise ValueError('设备型号或 ABI 缺失')
  samples=performance_samples(performance_outputs,api)
  return {'scope':'sample-coverage-only','api':api,'abi':abi,'model':model,
          'apk_sha256':tested_apks[str(debug.relative_to(ROOT))],'scenarios':samples}
 except (ValueError,RuntimeError,subprocess.SubprocessError) as exc:
  raise RuntimeError('性能采样未验证：'+str(exc)) from exc
phase('performance-sample-coverage',check_performance)

def export_components():
 # Raw diagnostics remain available when a check fails. Only this run's successful
 # method receipts and matching current device bytes can enter the coverage manifest.
 directory=OUT/'components'
 manifest=OUT/'component-coverage.json'
 manifest.unlink(missing_ok=True)
 with tempfile.TemporaryDirectory(dir=OUT) as fresh:
  checked(['adb','pull','/sdcard/Android/data/com.sy220284.dshmobile.debug/files/ui-audit/.',fresh])
  shutil.copytree(fresh,directory,dirs_exist_ok=True)
  frames=check_frames(Path(fresh),frame_outputs,expected_frames(JOURNEY_METHODS))
 manifest.write_text(json.dumps({'apks':tested_apks,'frames':frames},indent=2),encoding='utf-8')
 return {'verified':len(frames),'manifest':manifest.name,'sha256':file_sha256(manifest)}
phase('export-native-component-images',export_components)

# The repository retains only its latest three formal releases. Resolve and verify the
# published baseline at run time instead of pinning an asset that will be deleted.
release=OUT/'baseline-release.apk'
def baseline():
 api='https://api.github.com/repos/sy220284/777/releases/latest'
 headers={'Accept':'application/vnd.github+json','User-Agent':'777-native-ui-audit'}
 token=os.environ.get('GITHUB_TOKEN','').strip()
 if token:headers['Authorization']='Bearer '+token
 try:
  with urllib.request.urlopen(urllib.request.Request(api,headers=headers),timeout=30) as response:
   info=json.load(response)
  tag=info.get('tag_name','')
  if not re.fullmatch(r'v\d+\.\d+\.\d+-777\.\d+',tag):
   raise RuntimeError('Latest release has an unexpected tag: '+str(tag))
  target=info.get('target_commitish')
  if (info.get('draft') is not False or info.get('prerelease') is not False
      or not isinstance(target,str) or not re.fullmatch(r'[0-9a-f]{40}',target)):
   raise RuntimeError('Expected a published formal release with an exact source SHA')
  assets=[asset for asset in info.get('assets',[]) if asset.get('name')=='app-release.apk']
  if len(assets)!=1:raise RuntimeError('Latest formal release must have exactly one release APK')
  asset=assets[0]
  url=asset.get('browser_download_url','')
  expected_url=f'https://github.com/sy220284/777/releases/download/{tag}/app-release.apk'
  if url!=expected_url:raise RuntimeError('Release APK URL does not match the verified repository/tag')
  published_digest=asset.get('digest','')
  if not isinstance(published_digest,str) or not re.fullmatch(r'sha256:[0-9a-f]{64}',published_digest):
   raise RuntimeError('Release APK has no valid published SHA-256 digest')
  size=asset.get('size')
  if not isinstance(size,int) or size<1000000:
   raise RuntimeError('Release APK metadata has an invalid file size')
  with urllib.request.urlopen(urllib.request.Request(url,headers={'User-Agent':'777-native-ui-audit'}),timeout=180) as response:
   with release.open('wb') as output:shutil.copyfileobj(response,output,length=1024*1024)
  if release.stat().st_size!=size:raise RuntimeError('Release APK size differs from published asset metadata')
  digest=published_digest.removeprefix('sha256:')
  if file_sha256(release)!=digest:
   raise RuntimeError('Release APK SHA-256 differs from published asset metadata')
  evidence={'tag':tag,'target_commitish':target,'apk_sha256':digest,'size':size,'asset_url':url}
  (OUT/'baseline-release.json').write_text(json.dumps(evidence,ensure_ascii=False,indent=2),encoding='utf-8')
  print('Verified published baseline:',json.dumps(evidence,ensure_ascii=False),flush=True)
  return checked(['python3','tools/ui/native-page-audit.py','--apk',str(release),
   '--package','com.sy220284.dshmobile','--expected-sha256',digest,
   '--baseline-tag',tag,'--baseline-commit',target,'--output',str(OUT/'baseline')],timeout=420)
 finally:
  release.unlink(missing_ok=True)
phase('installed-release-page-tour',baseline,record=True)
phase('candidate-page-tour',lambda:checked(['python3','tools/ui/native-page-audit.py','--apk',str(debug),'--package','com.sy220284.dshmobile.debug',
 '--expected-sha256',tested_apks[str(debug.relative_to(ROOT))],'--trail-candidate','--output',str(OUT/'candidate')],timeout=420),record=True)
print(json.dumps(summary,ensure_ascii=False,indent=2),flush=True)
sys.exit(0 if all(item['passed'] for item in summary) else 1)
