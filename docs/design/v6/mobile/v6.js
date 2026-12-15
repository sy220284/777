/* 神言 V6.3 · 离线交互示例。核对来源：Android Compose 开发候选（基于 17626c17）。
 * 本演示不加载用户数据、不请求网络、不执行模型/插件/工具或文件操作。
 * 五条主路由；旧会话仅供浏览，演示状态在刷新时清除。
 */
'use strict';
const Q=new URLSearchParams(location.search);
const ROUTES=['HOME','WORKSPACE','TASKS','TOOLS','SETTINGS'];
const DRAWER_SHORTCUTS=['HOME','WORKSPACE','TASKS'];
const MANAGEMENT_ROUTES=['TOOLS','SETTINGS'];
const ROUTE_META={
    HOME:['会话首页','普通发送只请求回复','MessageCircle'],
    WORKSPACE:['项目与文件','文件、目录和成果','WorkspaceFiles'],
    TASKS:['任务与自动化','当前任务、定时安排与运行记录','Tasks'],
    TOOLS:['能力与连接','管理能力、连接与授权','Tools'],
    SETTINGS:['设置','外观、模型、权限与数据','Settings']
};
const SETTINGS={
    ROOT:'设置',SEARCH:'搜索设置',APPEARANCE:'外观与阅读',MODELS:'API 模型配置',
    MODEL_PERFORMANCE:'模型表现',ACCOUNT:'ChatGPT 账户',MODEL_USAGE:'用量与费用',
    MINIMAX_QUOTA:'MiniMax 套餐额度',PRICING:'API 价格',USAGE:'消耗计算',
    USAGE_LOG:'Token 消耗日志',USAGE_DETAIL:'消耗详情',MEMORY:'个性化与记忆',
    MEMORY_SETTINGS:'记忆设置',MEMORY_MANAGEMENT:'管理记忆',PERMISSIONS:'审批与设备权限',
    NOTIFICATIONS:'通知',ADVANCED:'高级与诊断',SESSION_STORAGE:'会话存储与备份',DIAGNOSTICS:'运行与诊断'
};
const ROOT_SETTINGS_GROUPS=[["模型与账户",["MODELS","ACCOUNT","MODEL_PERFORMANCE","MODEL_USAGE"]],["数据与记忆",["SESSION_STORAGE","MEMORY"]],["外观与体验",["APPEARANCE","NOTIFICATIONS"]],["系统与维护",["PERMISSIONS","ADVANCED"]]];
const SETTINGS_ICONS={
    APPEARANCE:'Appearance',MEMORY:'Memory',SESSION_STORAGE:'SessionStorage',
    MODELS:'Models',MODEL_PERFORMANCE:'Performance',ACCOUNT:'Account',NOTIFICATIONS:'Notifications',
    PERMISSIONS:'Permissions',ADVANCED:'Advanced',MINIMAX_QUOTA:'Quota',MODEL_USAGE:'Usage',USAGE:'Usage',
    USAGE_LOG:'Usage',PRICING:'ChatStyle',DIAGNOSTICS:'Advanced',MEMORY_SETTINGS:'ChatStyle',MEMORY_MANAGEMENT:'Memory'
};
// Each synthetic conversation owns its own draft and activity. Archives have neither.
function sampleSession(title,sample=false){
    return {title,sample,draft:'',messages:[],running:false,queued:[]};
}
const sessions=[sampleSession('整理旅行笔记',true)];
const state={
    route:ROUTES.includes(Q.get('route'))?Q.get('route'):'HOME',
    theme:['dark','matte'].includes(Q.get('theme'))?'matte':'light',
    settings:Object.hasOwn(SETTINGS,Q.get('settings'))?Q.get('settings'):'ROOT',
    toolView:Q.get('toolView')==='discover'?'discover':'installed',toolPane:'catalog',
    toolOwnedExpanded:false,toolAdvanced:false,drawer:Q.get('drawer')==='1',managementOpen:false,sheet:'',
    advanced:Q.get('advanced')==='1',wallpaper:false,tempo:1,
    settingsStack:['ROOT'],settingsReturnToTools:false,conversationFiles:false,fileTrail:[],fileQuery:'',taskSection:'PENDING',settingsQuery:'',toolQuery:'',usageCategory:'tokens',days:7,session:0
};
const current=()=>sessions[state.session];
const $=id=>document.getElementById(id),safe=s=>String(s).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const utilityIcon=name=>{
    const actionGlyph=['Image','MessageCircle'].includes(name);
    const src=window.V6_UTILITY_DATA?.[name]||window.V6_ASSET_DATA?.[name]||
        `../assets/${actionGlyph?'icons-actions':'icons-legacy-redrawn'}/${name}.svg`;
    return `<img alt="" class="utility-glyph" src="${src}">`;
};
const icon=(name,small=false)=>name==='MessageCircle'?`<span class="ico-plate sm">${utilityIcon(name)}</span>`:`<span class="ico-plate ${small?'sm':''}"><img alt="" src="${window.V6_ASSET_DATA?.[name]||`../assets/icons/${name}.svg`}"></span>`;
const action=(label,code,cls='')=>`<button class="action ${cls}" data-action="${code}">${label}</button>`;
const list=(name,desc,code,glyph='Settings',tail='›')=>`<button class="list-item" data-action="${code}">${icon(glyph,true)}<span class="slot"><span class="label">${name}</span>${desc?`<div class="descr">${desc}</div>`:''}</span><span class="trailing">${tail}</span></button>`;
const box=(title,html,cls='')=>`<section class="card ${cls}"><h3>${title}</h3>${html}</section>`;
const kicker=(title)=>`<div class="section-title">${title}</div>`;
const hero=(over,title,detail)=>`<div class="view-hero"><div class="overline">${over}</div><h2>${title}</h2><p>${detail}</p></div>`;
function toast(message){const n=$('toast');n.textContent=message;n.classList.add('visible');clearTimeout(window._toastTimer);window._toastTimer=setTimeout(()=>n.classList.remove('visible'),1750)}
function message(text,user=false){
    return `<div class="bubble-wrap${user?' user':''}"><div class="bubble${user?' user':''}">${safe(text)}</div></div>`;
}
function renderHome(){
    const session=current();
    const example=session.sample?
        message('帮我把周末的旅行笔记整理成一页，怎么写好读？',true)+
        message('从最想留住的那个瞬间写起。比如，先写清晨码头的那场雨，再把路线放在末尾，留给下次出发的自己。')+
        message('如果笔记已经保存在工作区呢？',true)+
        message('写下文件名和整理要求，再点「交给它执行」。直接发送只会收到回复，不会读取工作区。'):
        hero('NEW','从一条消息开始','普通消息只会收到回复。需要使用工具时，再点「交给它执行」。');
    const rows=session.messages.map(m=>message(m.text,true)+
        `<div class="work-line"><h4>${m.kind} · 示例</h4><p>${m.status}</p></div>`).join('');
    const progress=session.running?`<div class="row wrap">
        ${action('待响应的提问','sheet:question','secondary')}
        ${action('需要确认的动作','sheet:approval','secondary')}</div>`:'';
    return `<div class="chat-timeline"><div class="chat-date">静态示意 · 不发送网络请求</div>
        ${session.sample||!rows?example:''}${rows}${progress}
        ${session.queued.length?`<div class="notice">已排队 · ${session.queued.length} 项（仅演示）</div>`:''}</div>`;
}
// Synthetic records, not file handles. Navigation retains the originating search and preview.
const demoFiles=[
    ['文件产物','V6 全局设计规范.md','交付成果','工作记录 #12 · 生成时版本：未记录 · 预览为当前文件'],
    ['对话附件','码头的雨.jpg','其他文件','按原名展示上传的示例图片'],
    ['会话资料','旅行笔记.md','任务文件','当前会话引用的示例文件']
];
function fileRows(query){
    const key=query.trim().toLowerCase();
    return (current().sample?demoFiles:[]).map(([group,name,folder],id)=>
        (folder+'/'+name).toLowerCase().includes(key)?kicker(group)+list(name,folder,'preview:'+id,'WorkspaceFiles'):''
    ).join('')||'<p>没有匹配的示例文件。</p>';
}
function renderWorkspace(){
    const [view,id]=state.fileTrail.at(-1)||[state.conversationFiles?'conversation':'root'];
    if(view==='preview'){
        const [,name,folder,caption]=demoFiles[id];
        return box(name,`<p>${caption}</p><p>${folder}</p>`+
            (state.fileTrail.at(-2)?.[0]==='folder'?'':action('所在目录','locate:'+id,'secondary')));
    }
    if(view==='folder'){
        const [,name,folder]=demoFiles[id];
        return box(folder,list(name,'示例文件','preview:'+id,'WorkspaceFiles'))+
            action('选择文件','sheet:selectFiles','secondary');
    }
    if(view==='conversation')return `${hero('WORK / FILES','本次对话文件','示例按来源分组，支持按附件原名查找。')}
        <input type="search" id="files-query" class="text-field" aria-label="搜索本次对话文件" value="${safe(state.fileQuery)}" placeholder="本次对话 · 文件名或路径">
        <div id="file-results">${fileRows(state.fileQuery)}</div>`;
    return `${hero('WORK / FILES','项目与文件','查找范围：整个工作区 · 文件名或路径（仅示例）')}
        <div class="row wrap">${action('导入手机文件','sheet:importFile','secondary')}
        <button class="action quiet" aria-label="更多文件操作" data-action="sheet:fileActions">更多操作</button></div>
        ${list('任务文件','草稿、资料和过程文件','folder:2','WorkspaceFiles')}
        ${list('交付成果','查看任务交付的文件','folder:0','WorkspaceFiles')}
        ${list('本次对话文件','查看这次对话的附件、成果和引用文件','file-conversation','WorkspaceFiles')}
        ${list('其他文件','工作区其他内容','folder:1','WorkspaceFiles')}`;
}
function backFiles(){
    if(state.fileTrail.length){state.fileTrail.pop();drawPage();}
    else if(state.conversationFiles)showRoute('HOME');
}
const TASK_SECTIONS=[["PENDING","待处理"],["RUNNING","运行中"],["SCHEDULED","定时"],["HISTORY","历史"]];
function renderTasks(){
    const tabs=TASK_SECTIONS.map(([key,name])=>`<button data-action="task-tab:${key}" class="${state.taskSection===key?'active':''}" aria-pressed="${state.taskSection===key}">${name}</button>`).join('');
    let content='';
    switch(state.taskSection){
        case 'PENDING':
            content=box('后台任务 · 待处理',`<p>示例 · 只核对本次请求，无法核实时不能批准。</p>
                ${action('查看待确认操作','sheet:taskReview','secondary')}`);
            break;
        case 'RUNNING':
            content=sessions.map((item,i)=>item.running?
                list(safe(item.title),'打开原会话','session:'+i,'MessageCircle'):'').join('')+
                box('整理周报 · 周期任务示例',`<p>暂停后续不会中断本次执行。</p>
                <div class="row wrap">${action('停止本次','sheet:stopOccurrence','secondary')}
                ${action('暂停后续','sheet:pauseLater','quiet')}</div>`);
            break;
        case 'SCHEDULED':
            content=box('每日工作速览',`<p>每天早晨汇总新的项目动态和需要处理的事项。</p>
                <div class="row wrap">${action('详情','sheet:task','secondary')}${action('编辑','sheet:editTask','quiet')}
                ${action('立即运行一次','sheet:runOnce','secondary')}</div>`);
            break;
        case 'HISTORY':
            content=action('本次会话的工作记录','sheet:workDetail','secondary')+
                list('示例运行记录','打开所属会话','session:0','Tasks');
            break;
    }
    return `<div class="row spread">${kicker('离线示例')}${action('新建自动化','sheet:createTask','quiet')}</div>
        <div class="segmented task-sections" role="group" aria-label="任务分类">${tabs}</div>
        ${content}<p class="small">仅示意，不创建任务、不审批或停止实际操作。</p>`;
}
const skillList=[["本机技能","本地已安装技能","查看说明与来源，按任务需要执行。","已添加","Advanced","installed"],["GitHub 连接","已登记仓库连接","管理仓库、分支、PR 和实际授权状态。","已添加","Tools","installed"],["内置插件","本机已有插件","查看插件提供的能力及依赖状态。","已添加","Models","installed"],["MiniMax 技能","可添加的创作技能","安装前检查来源、权限和实际运行条件。","可添加","Quota","discover"],["添加 MCP 连接","手动连接 MCP 服务","登记和工具数量不等于可用；须核对目标并验证连接。","可配置","Tools","discover"]];
function renderTools(){
if(state.toolPane==='settings')return `${kicker('常用能力')}${list('网络搜索','连接可用时优先使用已配置搜索服务','sheet:pluginManage','Tools')}${list('DeepSeek 高质量搜索','付费 · 仅成功且有结果的请求计费','sheet:pluginManage','Tools')}${list('工具执行审批','默认（示例） · 前往审批与设备权限','tool:approval','Permissions')}${list('智能体设置','本机智能体运行配置','sheet:pluginManage','Advanced')}${kicker('高级配置')}${list('高级运行配置',state.toolAdvanced?'已展开':'按需展开','tool:advanced','Advanced')}${state.toolAdvanced?list('代理执行器','远端授权与连接验证','sheet:pluginManage','Advanced')+list('实时工具目录','检索实际注册的工具','sheet:pluginInfo','Tools'):''}<div class="notice">这是离线设计示意，真实开关状态、授权和工具目录由 Android 运行时提供。</div>`;
const matches=s=>[s[0],s[1],s[2]].join(' ').toLowerCase().includes(state.toolQuery.toLowerCase());
const owned=skillList.filter(s=>s[5]==='installed'&&matches(s)),available=skillList.filter(s=>s[5]==='discover'&&matches(s));
const connectors=s=>s[0].includes('GitHub')||s[0].includes('MCP');
const cards=a=>a.map(s=>list(s[0],s[1]+' · '+s[3],'sheet:pluginInfo',s[4])).join('');
const added=state.toolView==='installed',showOwned=state.toolOwnedExpanded;
return `${hero('EXTENSIONS','能力与连接','技能、插件与连接器统一管理，以下为离线示例。')}<input type="search" class="text-field" id="catalog-query" placeholder="搜索名称、说明或来源" aria-label="搜索示例能力" value="${safe(state.toolQuery)}"><div class="segmented">${[['installed','已添加'],['discover','发现']].map(([k,l])=>`<button data-action="tool-view:${k}" class="${state.toolView===k?'active':''}">${l}</button>`).join('')}</div><div style="height:12px"></div>${list('能力设置','网络搜索、执行授权与高级配置','tool:settings','Advanced')}${kicker(added?'已安装的技能与插件':'可添加的技能')}${cards((added?owned:available).filter(s=>!connectors(s)))}${kicker(added?'连接器':'可连接的服务')}${cards((added?owned:available).filter(connectors))}${!added?(action(showOwned?'收起已添加':'查看已添加','tool:owned','quiet')+(showOwned?kicker('已添加的项目')+cards(owned):'')):''}<div class="notice">离线演示不读取实际已安装项目、授权和运行状态；实际信息请在 Android 中查看。</div>`;
}
const settingListInfo={APPEARANCE:['主题、壁纸、透明度与动效','Appearance'],MEMORY:['记忆规则、管理与纠错','Memory'],SESSION_STORAGE:['会话、托管附件与媒体备份','SessionStorage'],MODELS:['已配置模型、额度、模型切换','Models'],MODEL_PERFORMANCE:['推理级别与模型表现','Performance'],MODEL_USAGE:['各模型用量、单价和预计费用','Usage'],ACCOUNT:['ChatGPT 官方账户连接','Account'],NOTIFICATIONS:['任务与工作状态提示','Notifications'],PERMISSIONS:['工具执行审批、系统授权','Permissions'],ADVANCED:['运行与诊断、运行权限与管理策略','Advanced']};
function settingsMatches(){
    const query=state.settingsQuery.toLowerCase().trim();
    const aliases={
        MODELS:'模型与账户 供应商 model',MODEL_USAGE:'模型价格与消耗 价格 费用 usage',
        USAGE:'token 用量 统计',ACCOUNT:'登录 订阅',ADVANCED:'运行策略',
        PERMISSIONS:'连接与权限 授权 工具执行审批 自动审批 全自动 默认审批 手动批准',
        SESSION_STORAGE:'会话与存储 本地会话存储 会话备份 导入 导出 恢复 backup restore'
    };
    const ids=Object.keys(SETTINGS_ICONS).filter(k=>
        [SETTINGS[k],settingListInfo[k]?.[0],aliases[k]].join(' ').toLowerCase().includes(query));
    return ids.map(k=>list(SETTINGS[k],'',`settings:${k}`,SETTINGS_ICONS[k])).join('')||'<p>没有匹配的设置</p>';
}
function renderSettings(){
    const s=state.settings;
    if(s==='ROOT')return `${hero('PREFERENCES','设置','按需要查找模型、权限和设备选项。')}
        ${list('搜索设置','','settings:SEARCH','Search')}
        ${ROOT_SETTINGS_GROUPS.map(([title,keys])=>kicker(title)+keys.map(k=>
            list(SETTINGS[k],'',`settings:${k}`,settingListInfo[k][1])).join('')).join('')}
        ${list('检查更新','演示不请求网络','sheet:update','Updates')}`;
    if(s==='SEARCH')return `<input type="search" class="text-field" id="settings-query"
        aria-label="搜索设置" placeholder="搜索设置" value="${safe(state.settingsQuery)}">
        <div id="settings-results">${settingsMatches()}</div>`;
if(s==='APPEARANCE')return renderAppearance();
if(s==='MODELS')return `${kicker('已配置模型')}${box('模型配置',`<p>能力标签依实际模型支持情况生成，切换后的能力入口随模型变化。</p>${list('MiniMax 官方模型','已配置 / 额度入口按真实账户出现','sheet:model','Models')}${list('DeepSeek','已配置模型 · 消耗单独统计','sheet:model','Models')}`)}`;
if(s==='MEMORY')return `${box('记忆',`<p>记录经历与承诺时保留来源，纠正后需要同步误解状态。</p>${list('记忆管理','查看、定位和修改记录','settings:MEMORY_MANAGEMENT','Memory')}${list('记忆设置','配置记忆检索与上下文','settings:MEMORY_SETTINGS','Memory')}`)}`;
if(s==='ACCOUNT')return `${box('官方账户',`<p>账号连接与套餐请求使用官方授权范围，不把不同路线的 API 用量混为一谈。</p>${action('测试连接','sheet:connect','secondary')}`)}${box('可用模型',`<p>模型数量在列表标题显示，不额外生成顶部数量胶囊。</p>`)}`;
if(s==='MODEL_PERFORMANCE')return `${hero('MODEL','模型表现','调节上限的布局示例，不修改模型。')}${box('推理强度上限',`<p>可用上限由已配置模型的能力决定。</p><div class="segmented"><button class="active">自动</button><button>轻量</button><button>标准</button><button>深入</button></div>`)}${box('温度上限',`<label class="form-line"><span>温度上限</span><span class="small">1.00</span></label><input class="slider" type="range" min="1" max="2" step="0.05" value="1" aria-label="温度上限示意"><div class="row spread small"><span>1.00</span><span>2.00</span></div><p>此处为调整生成偏好的界面预览；不会修改已配置模型。</p>`)}`;
if(s==='MODEL_USAGE')return `${hero('MODELS','用量与费用','页面示意，不读取真实用量。')}
    ${box('用量导航',list('API 价格','查看价格配置','settings:PRICING','ChatStyle')+
        list('消耗计算','模型用量、搜索消耗和请求记录','settings:USAGE','Usage')+
        list('MiniMax 套餐额度','仅符合查询条件时出现 · 示例','settings:MINIMAX_QUOTA','Quota'))}`;
if(s==='MINIMAX_QUOTA')return `${hero('PROVIDER QUOTA','MiniMax 套餐额度','服务商套餐剩余与本地 token 消耗分开显示。')}${box('已连接模型',list('MiniMax 模型','尚未从本地设计样张读取任何账号信息','settings:MODELS','Models'))}${box('官方套餐剩余',`<p>间隔额度与周额度根据官方响应渲染；只有请求成功后才显示数值。</p><div class="row spread"><span class="small">间隔额度</span><span class="status">尚未查询</span></div><div class="quota-track"><div style="width:0%"></div></div><div class="row spread"><span class="small">周额度</span><span class="status">尚未查询</span></div><div class="quota-track"><div style="width:0%"></div></div>${action('查询额度（演示）','sheet:quota','secondary')}<p>套餐额度仅来自服务商查询结果，不与 API 用量混算。</p>`)} `;
if(s==='PRICING')return `${hero('PRICING','价格配置','只有真实配置才进入费用计算。')}${box('模型价格',`<p>这里展示尚未连接计费数据时的价格配置页面状态。</p><div class="pricing-row"><span>输入 Token 单价</span><strong>未读取</strong></div><div class="pricing-row"><span>输出 Token 单价</span><strong>未读取</strong></div><div class="pricing-row"><span>缓存命中单价</span><strong>未读取</strong></div>${action('编辑价格（演示）','sheet:pricing','secondary')}`)}${box('关联统计',list('查看用量','历史请求按实际价格配置计价','settings:USAGE','Usage'))}`;
if(s==='USAGE'){
    const tokens=state.usageCategory==='tokens';
    return `<div class="segmented">${[['tokens','模型用量'],['search','搜索消耗']].map(([id,label])=>
        `<button data-action="usage:${id}" aria-pressed="${state.usageCategory===id}" class="${state.usageCategory===id?'active':''}">${label}</button>`).join('')}</div>
        ${box('统计范围',`${tokens?list('全部模型','可选择已配置或有历史记录的模型','sheet:usageModel','Models'):''}
        <div class="segmented">${[7,30,90].map(d=>`<button data-action="days:${d}" class="${state.days===d?'active':''}">${d} 天</button>`).join('')}</div>
        <p>最近 ${state.days} 天 · 未读取真实${tokens?'模型用量':'搜索消耗'}。</p>`)}
        ${tokens?box('查看记录',list('日志','未上报不按零计算；部分费用只显示已知小计','settings:USAGE_LOG','Usage')+list('API 价格','金额依赖实际单价','settings:PRICING','ChatStyle')):''}`;
}
if(s==='USAGE_LOG')return `${hero('REQUESTS','Token 消耗日志','按时间查看模型请求。')}
    ${box('请求列表',`<div class="empty-state"><strong>当前示例没有真实请求记录</strong>
    ${action('查看详情示意','settings:USAGE_DETAIL','secondary')}</div>`)}`;
if(s==='USAGE_DETAIL')return `${hero('DETAIL','用量详情','真实详情由请求 ID / 会话分组导航状态确定。')}${box('请求概要',`<div class="pricing-row"><span>模型</span><strong>未选择请求</strong></div><div class="pricing-row"><span>请求来源</span><strong>—</strong></div><div class="pricing-row"><span>输入 / 输出 / 缓存</span><strong>— / — / —</strong></div><div class="pricing-row"><span>思考 Tokens</span><strong>—</strong></div><p>不伪造任何模型用量、时间或计费结果。</p>`)}${box('返回记录',list('用量日志','选择一条真实请求后才有详细数值','settings:USAGE_LOG','Usage'))}`;
if(s==='MEMORY_SETTINGS')return `${hero('MEMORY','记忆设置','记忆偏好、自动召回和规则由用户控制。')}${box('召回与保存',`<label class="form-line"><span>自动召回</span><input class="toggle" type="checkbox" aria-label="自动召回示意"></label><p>根据权限和当前场景检索相关记忆。</p><label class="form-line"><span>自动记忆</span><input class="toggle" type="checkbox" aria-label="自动记忆示意"></label><p>持久化前遵守真实记录与用户表达边界。</p>`)}${box('个人规则',list('用户规则','打开编辑弹窗并保留当前真实设置','sheet:memoryRules','Memory'))}`;
if(s==='MEMORY_MANAGEMENT')return `${hero('MEMORY STORE','记忆管理','先检索完整可见记忆，再按游标加载与纠正记录。')}${box('检索和筛选',`<input class="text-field" aria-label="搜索记忆记录（设计示意）" placeholder="查找记忆内容或来源" /><div class="segmented" style="margin-top:10px"><button class="active">全部</button><button>事实</button><button>经历</button><button>偏好</button></div>`)}${box('记录列表',`<div class="empty-state"><strong>当前没有导入真实记忆</strong><p>你可以根据来源、类型或关键词查找记忆。当前没有可显示的记录；加载更多不会只限于最新 100 条。</p></div>${action('添加消息记忆（演示）','sheet:addMemory','secondary')}`)}${box('记忆偏好',list('记忆设置','自动召回与自动记忆','settings:MEMORY_SETTINGS','Memory'))}`;
if(s==='ADVANCED')return box('高级与诊断',
    list('运行与诊断','网络、环境与日志','settings:DIAGNOSTICS','Advanced'))+box('运行权限与管理策略','<p>实际策略由设备和运行环境决定。</p>');
if(s==='DIAGNOSTICS')return box('运行与诊断','<p>可查看网络诊断、环境能力和导出选项。演示不读取设备信息。</p>');
if(s==='NOTIFICATIONS')return box('后台任务',`<p>通知偏好示意，不修改设备权限。</p>
    ${['任务结果','失败提醒','待处理事项','通知免打扰'].map(n=>`<label class="form-line"><span>${n}</span><input class="toggle" type="checkbox"></label>`).join('')}`);
if(s==='SESSION_STORAGE')return box('会话存储与备份',
    '<p>普通备份包含会话和托管附件。完整备份另含媒体工作室记录和原件。两者均不含旧版独立的人物资料和手记文件。</p>'+
    list('导出全部本地会话','示例不访问设备文件','sheet:storage','SessionStorage')+
    list('导入会话备份（重启后生效）','SQLite 备份可合并；旧版会话 ZIP 只可导入空会话库。','sheet:storage','SessionStorage'));
if(s==='PERMISSIONS')return box('工具执行审批',
    '<p>当前：默认（示例）。同一台设备上的会话共用策略；系统权限仍单独生效。</p>'+
    list('默认','低风险操作经安全策略确认后自动进行，其余逐次询问。','sheet:policyDefault','Permissions')+
    list('手动批准','对需要授权的操作逐次询问。','sheet:policyManual','Permissions')+
    list('全自动','高风险操作可能无需逐次确认。','sheet:policyAuto','Permissions'))+
    box('设备权限',list('查看设备权限','按需申请，不能通过更改审批策略获取。','sheet:permission','Permissions'));
return `${box(SETTINGS[s],`<p>此页面尚未连接真实内容，相关设置会在可用时展示。</p>${action('返回设置','settings:ROOT','secondary')}`)}`}
function renderAppearance(){return `${kicker('外观风格')}${box('主题',`<div class="segmented">${[['light','典雅白'],['matte','磨砂黑']].map(([k,v])=>`<button class="${state.theme===k?'active':''}" data-action="theme:${k}">${v}</button>`).join('')}</div>`)}${box('实时预览',`<div class="preview-thread"><div class="small">你好，今天也有一些有趣的事情可以聊。</div><div class="mini-user"><span>我来啦 ✨</span></div></div>`)}${box('背景',`${list('设置背景图片','从相册选择背景，界面将自动适配文字对比度','sheet:wallpaper','Appearance')}`,'slim')}<div class="card"><details id="advanced" ${state.advanced?'open':''}><summary>高级外观</summary><div class="small" style="margin-bottom:8px">默认折叠；所有调节与全局材质、动效来源一致。</div>${[['色彩与背景','环境光',0.5],['材质与透明度','透明度',0.5],['动效与动画','动画节奏',1],['组件视觉','强调强度',0.5]].map(([section,label,val],i)=>`<div class="appearance-control"><div class="small" style="font-weight:700;margin-top:7px">${section}</div><label class="form-line"><span>${label}</span><input class="slider" type="range" ${i===2?'min="0.7" max="1.3" step="0.1" value="'+state.tempo+'"':'min="0" max="1" step="0.05" value="'+val+'"'} data-setting="${i===2?'tempo':i===1?'alpha':i===0?'ambient':'strength'}" ${i===0&&state.wallpaper?'disabled':''}></label>${i===0?'<label class="form-line"><span>智能对比</span><input class="toggle" type="checkbox" checked></label>':''}</div>`).join('')}${action('恢复高级默认','reset-appearance','secondary')}</details></div>`}
function renderComposer(){
    const dock=$('bottom-dock');
    if(state.route!=='HOME'){dock.innerHTML='';return;}
    const session=current(),running=session.running;
    dock.innerHTML=`<div class="composer">
        <textarea id="composer-input" rows="2" aria-label="输入消息"
            placeholder="发消息，或选择「交给它执行」使用工具">${safe(session.draft)}</textarea>
        <div class="composer-actions">
            <div class="actions-scroll">
                <button data-action="sheet:plus" aria-label="添加内容">＋</button>
                <button data-action="sheet:model">模型</button>
                <button data-action="sheet:plan">计划</button>
            </div>
            ${running?'':`<div class="task-pair">
                ${action('交给它执行','execute','execute')}
                <button class="icon-button" data-action="sheet:executionOptions" aria-label="执行选项" aria-haspopup="dialog" title="执行选项">
                    <svg viewBox="0 0 24 24" aria-hidden="true"><path d="m6 9 6 6 6-6"/></svg>
                </button>
            </div>`}
            ${running?'<button class="compose-stop" data-action="stop">停止</button>':
                '<button class="compose-send" data-action="send" aria-label="发送消息">发送</button>'}
        </div>
        ${running?`<div class="draft-actions row" hidden>${action('排队','sheet:queue','secondary')}${action('立即调整','sheet:steer','quiet')}</div>`:''}
    </div>`;
    const input=$('composer-input');
    function refresh(){
        session.draft=input.value;
        const empty=!session.draft.trim();
        dock.querySelectorAll('[data-action="send"],[data-action="execute"]').forEach(b=>b.disabled=empty);
        const row=dock.querySelector('.draft-actions');
        if(row)row.hidden=empty;
    }
    input.addEventListener('input',refresh);
    refresh();
}
const settingsSubtitle=(id)=>({ROOT:'全局偏好与个人设置',MODEL_PERFORMANCE:'推理级别与生成参数',MODEL_USAGE:'各模型使用记录',MINIMAX_QUOTA:'服务商套餐查询',PRICING:'费用与单价设置',USAGE:'Token 统计和趋势',USAGE_LOG:'模型请求记录',USAGE_DETAIL:'单次请求明细',MEMORY_SETTINGS:'记忆行为与检索',MEMORY_MANAGEMENT:'查看、修订、筛选记录',NOTIFICATIONS:'提醒与通知规则',APPEARANCE:'主题与背景设置',PERMISSIONS:'隐私与授权',DIAGNOSTICS:'运行状态与错误追踪'})[id]||'个人设置';
function backSettings(){
    if(state.settingsStack.length>1){
        state.settingsStack.pop();
        state.settings=state.settingsStack.at(-1);
    }else if(state.settingsReturnToTools){
        state.settingsReturnToTools=false;
        state.route='TOOLS';
        state.toolPane='settings';
        state.settings='ROOT';
        state.settingsStack=['ROOT'];
    }else if(state.settings!=='ROOT'){
        state.settings='ROOT';
        state.settingsStack=['ROOT'];
    }else state.route='HOME';
    drawPage();
}
function drawPage(){
    $('open-work').hidden=state.route!=='HOME';
    $('conversation-more').hidden=state.route!=='HOME';
    const p=$('page');$('page-title').textContent=state.route==='HOME'?current().title:state.route==='SETTINGS'?SETTINGS[state.settings]:state.route==='TOOLS'&&state.toolPane==='settings'?'能力设置':ROUTE_META[state.route][0];$('page-subtitle').textContent=state.route==='SETTINGS'?settingsSubtitle(state.settings):state.route==='TOOLS'&&state.toolPane==='settings'?'搜索、授权与高级配置':state.route==='HOME'&&current().running?'演示运行中 · 未调用工具':ROUTE_META[state.route][1];const hasFileBack=state.route==='WORKSPACE'&&(state.conversationFiles||state.fileTrail.length>0);const back=hasFileBack||(state.route==='SETTINGS'&&state.settings!=='ROOT')||(state.route==='TOOLS'&&state.toolPane==='settings');const top=document.querySelector('.topbar .icon-button');
top.dataset.action=hasFileBack?'files-back':back?(state.route==='TOOLS'?'tool:back':'settings-back'):'drawer';top.setAttribute('aria-label',back?'返回上一级':'打开侧栏');top.innerHTML=back?'<svg viewBox="0 0 24 24"><path d="M19 12H5m6-6-6 6 6 6"/></svg>':'<svg viewBox="0 0 24 24"><path d="M4 7h16M4 12h16M4 17h10"/></svg>';
p.innerHTML=({HOME:renderHome,WORKSPACE:renderWorkspace,TASKS:renderTasks,TOOLS:renderTools,SETTINGS:renderSettings}[state.route])();renderComposer();renderDrawer();$('desktop-nav').innerHTML=ROUTES.map(r=>`<button class="${state.route===r?'active':''}" data-action="route:${r}">${ROUTE_META[r][0]}</button>`).join('');document.body.dataset.theme=state.theme;document.querySelectorAll('[data-theme-option]').forEach(b=>b.classList.toggle('active',b.dataset.themeOption===state.theme));const advanced=$('advanced');if(advanced)advanced.addEventListener('toggle',()=>state.advanced=advanced.open);}
function renderDrawer(){
    const q=$('drawer-search').value.trim().toLowerCase();
    const matches=label=>label.toLowerCase().includes(q);
    if(q||!state.drawer)state.managementOpen=false;
    const children=state.managementOpen?MANAGEMENT_ROUTES.map(id=>
        list(ROUTE_META[id][0],'',`route:${id}`,ROUTE_META[id][2])).join(''):'';
    const management=`<button class="list-item" data-action="management-toggle"
        aria-expanded="${state.managementOpen}" aria-controls="management-children">
        ${icon('Settings',true)}<span class="slot"><span class="label">管理</span></span>
        <span class="trailing" aria-hidden="true">${state.managementOpen?'⌃':'⌄'}</span></button>
        <div id="management-children" class="management-children"${children?'':' hidden'}>${children}</div>`;
    const links=q?'':DRAWER_SHORTCUTS.map(id=>
        list(ROUTE_META[id][0],'',`route:${id}`,ROUTE_META[id][2])).join('');
    const sessionsList=sessions.map((s,i)=>matches(s.title)?
        list(s.title,[i===state.session?'当前':'',s.running?'演示运行中':''].filter(Boolean).join(' · '),`session:${i}`,'NewSession'):'').join('');
    const archive=matches('山间随笔 只读归档')?list('山间随笔','只读归档','sheet:archive','Reader'):'';
    const task=q&&matches('每日工作速览')?list('每日工作速览','任务与自动化','sheet:task','Tasks'):'';
    const file=q&&matches('V6 全局设计规范.md')?list('V6 全局设计规范.md','项目与文件','sheet:file','WorkspaceFiles'):'';
    const results=links+sessionsList+archive+task+file;
    $('drawer-items').innerHTML=`${action('新建会话','sheet:newSession','block secondary')}
        ${links?`<div class="drawer-group">功能入口</div><div class="drawer-list">${links}${management}</div>`:''}
        ${sessionsList||archive?`<div class="drawer-group">最近会话</div><div class="drawer-list">${sessionsList}${archive}</div>`:''}
        ${task}${file}${results?'':'<p class="small">没有匹配的示例</p>'}`;
    $('drawer').classList.toggle('visible',state.drawer);
    $('drawer-scrim').classList.toggle('visible',state.drawer);
    $('drawer').inert=!state.drawer||!!state.sheet;
    syncFocusLayer();
}
const dialogs={
    conversationMore:['更多','当前会话'],
    executionOptions:['执行选项','只提交本次草稿，不会改变之后的普通发送。'],
    confirmStop:['停止本次任务？','未提交的草稿会保留。'],
    fileActions:['更多操作','具体可用项由项目、目录和权限决定。'],
    importFile:['导入手机文件','本演示不会打开系统文件选择器。'],
    selectFiles:['选择文件','筛选不会清除已选文件。分享或保存前请核对隐藏的已选项。本演示不导出数据。'],
    projects:['管理项目','登记文件夹不自动改绑，切换已关联项目需确认。取消关联不会移除登记。移除登记需确认，不删除文件、仓库或会话历史。'],
    review:['代码审查','「同时审查新建文件」只对本次面板和本仓库有效。示例不会读取仓库。'],
    downloads:['打开下载','示例不会打开设备目录。'],
    file:['文件预览','V6 全局设计规范.md · 示意内容，不打开真实文件。'],
    createTask:['新建自动化','设置任务、时间和重复方式。此处不会创建计划。'],
    createManual:['手动创建','实际任务需要确认时间和重复方式，此处为流程示意。'],
    createViaChat:['通过会话创建','先与助手确认目标、时间和重复规则。演示不提交草稿。'],
    runOnce:['立即运行一次','每日工作速览 · 汇总新的项目动态和需要处理的事项。正式应用会在任务专用会话执行，可能访问外部服务；定时规则不变。这里不会实际执行。'],
    editTask:['编辑自动化','本页仅示意，不改变真实任务时间。'],
    taskReview:['确认本次工具操作','先核实原会话和操作范围。仅当前请求可选择「审批并继续」或「拒绝本次」，关闭不等于拒绝。离线稿不作决定。'],
    stopOccurrence:['停止本次','仅结束本次执行，不删除排程。本页仅为说明。'],
    pauseLater:['暂停后续','本次执行结束后，计划将暂停。本页仅为说明。'],
    task:['每日工作速览','每天早晨汇总项目动态，仅展示示例排程。'],
    archive:['历史记录','只读归档 · 只能查看和搜索。新会话不会带入这里的内容。'],
    newSession:['新建会话','下方操作只切换本页示例，不导入真实资料。'],
    usageModel:['选择模型','可选全部模型或有用量记录的指定模型。'],
    workDetail:['工作记录与交付','当前会话的历史、目标步骤及成果来源。'],
    workRequirements:['目标与交付','关联来源不能代替验收。'],
    plus:['添加内容','多模态创作仅在模型和账户符合条件时可用。'],
    attachment:['附件与创作','示例不启用相机、不打开文件、不发起创作。'],
    model:['选择模型','可用档位根据具体型号、协议和设置上限决定。'],
    plan:['计划','实际计划与执行进度由任务状态决定。'],
    approval:['待确认的操作','核对实际操作、授权范围与后果。此处不会批准操作。'],
    policyDefault:['更改设备审批策略：默认','先核对等待项和适用范围。本页仅演示，不更改设置或批准请求。'],
    policyManual:['更改设备审批策略：手动批准','只对后续请求生效时，已有待处理请求仍需逐项处理。仅演示，不保存。'],
    policyAuto:['在本设备开启全自动审批？','高风险步骤可能自动执行。需核对适用范围，区分仅后续请求与同时批准明确列出的适用项。此处不更改设置或批准请求。'],
    storage:['会话存储与备份','演示不会读取文件、写入备份或恢复数据。'],
    permission:['设备权限','系统单独管理设备授权。演示不会申请真实权限。'],
    question:['等待你的回答','选项仅作示意，不提交答案。'],
    steer:['立即调整','针对正在执行的任务。不在演示里提交新指令。'],
    queue:['排队','只在这份演示里排队，不发送给模型；刷新后清除。'],
    artifact:['查看成果','在会话原位置或工作区查看已有成果。'],
    update:['检查更新','正式应用在设置中直接检查。本页不发起联网请求。'],
    pluginInfo:['能力详情','核对来源、安装状态和所需授权。'],
    pluginManage:['能力设置','真实权限和连接状态请在 Android 端检查。'],
    wallpaper:['设置背景','可选择设备相册中的背景图片。此处不读取相册。']
};
const archiveMessages=['码头下起了雨。','我把船票夹进了书里，等雨停了再走。'];
function archiveRows(q){
    const messages=archiveMessages.filter(m=>m.includes(q.trim()));
    return messages.map(m=>`<p>${m}</p>`).join('')||'<p>没有匹配的历史消息</p>';
}
function syncFocusLayer(){
    const overlay=state.drawer||!!state.sheet;
    document.querySelectorAll('.topbar,#page,#bottom-dock,.desktop-caption,.inspector').forEach(el=>el.inert=overlay);
    $('sheet').inert=!state.sheet;
}
function renderSheet(){
    const el=$('sheet');
    const open=Boolean(state.sheet);
    el.classList.toggle('visible',open);
    $('sheet-scrim').classList.toggle('visible',open);
    el.setAttribute('aria-hidden',String(!open));
    $('phone').toggleAttribute('data-modal',open);
    syncFocusLayer();
    if(!open){el.replaceChildren();return;}
    const [title,text]=Object.hasOwn(dialogs,state.sheet)?dialogs[state.sheet]:['操作详情','示例不接入真实数据，不提交任何操作。'];
    el.setAttribute('aria-label',title);
    let html=`<div class="sheet-handle"></div><h3>${title}</h3><p class="small">${text}</p>`;
    if(state.sheet==='createTask')html+=list('手动创建','','sheet:createManual','Tasks')+
        list('通过会话创建','','sheet:createViaChat','MessageCircle');
    if(state.sheet==='fileActions')html+=list('管理项目','','sheet:projects','WorkspaceFiles')+
        list('代码审查','','sheet:review','WorkspaceFiles')+list('打开下载','','sheet:downloads','WorkspaceFiles');
    if(state.sheet==='conversationMore')html+=list('本次对话文件','查看当前会话的文件','conversation-files','WorkspaceFiles');
    if(state.sheet==='executionOptions'){
        const disabled=!current().draft.trim()||current().running?' disabled':'';
        html+=[['execute','交给它执行','只执行本次任务'],['execute-team','团队协作执行','多位助手协作，会增加用量']]
            .map(([verb,label,hint])=>`<button class="list-item" data-action="${verb}"${disabled}>
                <span class="slot"><span class="label">${label}</span><span class="descr">${hint}</span></span>
            </button>`).join('');
    }
    if(state.sheet==='queue')html+=action('加入示例队列','queue-demo','secondary');
    if(state.sheet==='confirmStop')html+=`<p>同时取消 ${current().queued.length} 个待发项，不会自动重发。</p>`+
        action('停止并取消待发项','stop-confirm','secondary');
    if(state.sheet==='newSession')html+=list('继续当前任务','','new:continue','Tasks')+
        list('独立新对话','','new:independent','NewSession');
    if(state.sheet==='archive')html+=`<input class="text-field" id="archive-query" type="search"
        placeholder="搜索历史消息" aria-label="搜索历史消息">
        <div class="archive-results" id="archive-results" aria-live="polite">${archiveRows('')}</div>`;
    if(state.sheet==='workDetail')html+=`<div class="segmented"><button class="active" data-action="sheet:workDetail">工作记录</button>
        <button data-action="sheet:workRequirements">目标与交付</button></div>
        ${box('记录列表','<p>没有真实执行记录。工具结果未知与失败应分别展示。</p>')}`;
    if(state.sheet==='workRequirements')html+=box('目标与步骤','<p>由实际任务提供，此处不推断完成。</p>')+
        box('关联成果版本','<p>选择文件、核验内容版本后关联；失败时保留选择。</p>')+
        action('工作记录','sheet:workDetail','secondary');
    if(state.sheet==='plus')html+=`<div class="sheet-grid">${[['Attachment','拍照'],['Image','图片'],['FilePreview','文件'],['Automation','多模态创作']].map(([g,label])=>
        `<button data-action="sheet:attachment">${utilityIcon(g)}${label}</button>`).join('')}</div>`;
    if(state.sheet==='question')html+=`<label class="form-line"><span>选项一（示例）</span><input type="radio" name="demo" checked></label>
        <label class="form-line"><span>选项二（示例）</span><input type="radio" name="demo"></label>`;
    html+=`<div class="sheet-footer">${action('关闭','close-sheet','secondary')}
        ${state.sheet==='runOnce'?action('确认运行一次（仅演示）','close-sheet','primary'):''}
        ${state.sheet==='archive'?action('新建会话','new:archive','primary'):''}
        ${['approval','question'].includes(state.sheet)?action('仅演示确认','close-sheet','primary'):''}</div>`;
    el.innerHTML=html;
    el.scrollTop=0;
    el.querySelector('button,input')?.focus({preventScroll:true});
}
let returnToDrawer=false,focusOrigin=null;
function closeSheet(){
    state.sheet='';
    state.drawer=returnToDrawer;
    returnToDrawer=false;
    renderSheet();
    renderDrawer();
    if(focusOrigin?.isConnected&&!focusOrigin.closest('[inert]'))focusOrigin.focus();
    else if(state.drawer)$('drawer-search').focus();
    focusOrigin=null;
}
function showRoute(route,conversationFiles=false){
    state.drawer=false;
    state.sheet='';
    returnToDrawer=false;
    focusOrigin=null;
    renderSheet();
    state.route=route;
    state.conversationFiles=route==='WORKSPACE'&&conversationFiles;
    state.fileTrail=[];
    state.fileQuery='';
    state.settingsReturnToTools=false;
    state.toolPane='catalog';
    state.settings='ROOT';
    state.settingsStack=['ROOT'];
    $('drawer-search').value='';
    drawPage();
    $('page').scrollTop=0;
}
function submitExample(delivery){
    const s=current();
    if(!s.draft.trim()||s.running)return;
    if(!['send','execute','execute-team'].includes(delivery))return;
    if(state.sheet==='executionOptions')closeSheet();
    const task=delivery!=='send';
    s.messages.push({text:s.draft,kind:delivery==='execute-team'?'团队协作执行':task?'执行任务':'普通发送',
        status:task?'演示运行中。真实工具须按配置、权限和审批执行。':'只请求回复，不调用工具。此处未连接模型。'});
    s.running=task;
    s.draft='';
    drawPage();
    $('page').scrollTop=$('page').scrollHeight;
}
function dispatch(code){
    const [verb,arg]=code.split(':');
    switch(verb){
        case 'route': if(ROUTES.includes(arg))showRoute(arg);break;
        case 'session': state.session=Number(arg);showRoute('HOME');break;
        case 'new':
            sessions.push(sampleSession(arg==='continue'?'继续当前任务':'新会话 '+(sessions.length+1)));
            state.session=sessions.length-1;
            showRoute('HOME');
            break;
        case 'settings':
            if(!Object.hasOwn(SETTINGS,arg))break;
            if(state.settings!==arg)state.settingsStack.push(arg);
            state.settings=arg;state.route='SETTINGS';
            drawPage();$('page').scrollTop=0;break;
        case 'settings-back':backSettings();break;
        case 'usage':state.usageCategory=arg;drawPage();break;
        case 'days':state.days=Number(arg);drawPage();break;
        case 'theme':state.theme=arg;drawPage();break;
        case 'theme-next':dispatch('theme:'+(state.theme==='light'?'matte':'light'));break;
        case 'task-tab':
            if(TASK_SECTIONS.some(([key])=>key===arg)){
                state.taskSection=arg;drawPage();
                const tab=$('page').querySelector(`[data-action="task-tab:${arg}"]`);
                tab?.focus({preventScroll:true});
                tab?.scrollIntoView({block:'nearest',inline:'nearest'});
            }
            break;
        case 'tool-view':state.toolView=arg;drawPage();break;
        case 'tool':
            if(arg==='settings')state.toolPane='settings';
            else if(arg==='approval'){
                state.route='SETTINGS';
                state.settings='PERMISSIONS';
                state.settingsStack=['PERMISSIONS'];
                state.settingsReturnToTools=true;
                $('page').scrollTop=0;
            }
            else if(arg==='back')state.toolPane='catalog';
            else if(arg==='owned')state.toolOwnedExpanded=!state.toolOwnedExpanded;
            else if(arg==='advanced')state.toolAdvanced=!state.toolAdvanced;
            drawPage();break;
        case 'sheet':
            if(!state.sheet){returnToDrawer=state.drawer;focusOrigin=document.activeElement;}
            state.drawer=false;
            state.sheet=arg;renderDrawer();renderSheet();break;
        case 'close-sheet':closeSheet();break;
        case 'management-toggle':
            if(!state.drawer||$('drawer-search').value.trim())break;
            state.managementOpen=!state.managementOpen;
            renderDrawer();
            $('drawer').querySelector('[data-action="management-toggle"]')?.focus();
            break;
        case 'drawer':state.drawer=true;renderDrawer();$('drawer').querySelector('button').focus();break;
        case 'close-drawer':state.drawer=false;renderDrawer();document.querySelector('.topbar button').focus();break;
        case 'file-conversation':state.fileTrail.push(['conversation']);state.fileQuery='';drawPage();break;
        case 'files-back':backFiles();break;
        case 'folder':case 'preview':case 'locate':
            if(!demoFiles[Number(arg)])break;
            state.fileTrail.push([verb==='locate'?'folder':verb,Number(arg)]);
            drawPage();$('page').scrollTop=0;break;
        case 'conversation-files':showRoute('WORKSPACE',true);break;
        case 'send':case 'execute':case 'execute-team':submitExample(verb);break;
        case 'queue-demo':
            if(state.sheet==='queue'&&current().running&&current().draft.trim()){
                current().queued.push(current().draft);
                current().draft='';
                closeSheet();
                drawPage();
            }
            break;
        case 'stop':case 'stop-confirm':
            if(!current().running)break;
            if(verb==='stop'&&current().queued.length){dispatch('sheet:confirmStop');break;}
            if(verb==='stop-confirm'){
                if(state.sheet!=='confirmStop'||!current().queued.length)break;
                closeSheet();
                current().queued=[];
            }
            current().running=false;
            current().messages.at(-1).status='演示已停止，未调用真实工具。';
            drawPage();
            break;
        case 'reset-appearance':
            state.tempo=1;state.wallpaper=false;
            document.documentElement.style.removeProperty('--duration');
            drawPage();toast('仅重置示例参数');break;
    }
}
document.addEventListener('click',e=>{
    const control=e.target.closest('[data-action]');
    if(control)dispatch(control.dataset.action);
    const theme=e.target.closest('[data-theme-option]');
    if(theme)dispatch('theme:'+theme.dataset.themeOption);
});
document.addEventListener('keydown',e=>{
    const layer=state.sheet?$('sheet'):state.drawer?$('drawer'):null;
    if(e.key==='Tab'&&layer){
        const fields=[...layer.querySelectorAll('button:not(:disabled),input:not(:disabled)')];
        const first=fields[0],last=fields.at(-1);
        if(!first)return;
        if(e.shiftKey&&(document.activeElement===first||!layer.contains(document.activeElement))){
            last.focus();e.preventDefault();
        }else if(!e.shiftKey&&(document.activeElement===last||!layer.contains(document.activeElement))){
            first.focus();e.preventDefault();
        }
    }
    if(e.key==='Escape'){
        if(state.sheet)closeSheet();
        else if(state.drawer&&state.managementOpen)dispatch('management-toggle');
        else if(state.drawer)dispatch('close-drawer');
        else if(state.route==='WORKSPACE'&&(state.fileTrail.length||state.conversationFiles))backFiles();
        else if(state.route==='SETTINGS'&&state.settings!=='ROOT')backSettings();
        else if(state.route==='TOOLS'&&state.toolPane==='settings')dispatch('tool:back');
    }
});
document.addEventListener('input',e=>{
    const el=e.target;
    if(el.dataset.setting==='tempo'){
        state.tempo=Number(el.value);
        document.documentElement.style.setProperty('--duration',String(.29*state.tempo)+'s');
    }else if(el.id==='archive-query')$('archive-results').innerHTML=archiveRows(el.value);
    else if(el.id==='files-query'){
        state.fileQuery=el.value;
        $('file-results').innerHTML=fileRows(state.fileQuery);
    }
    else if(el.id==='settings-query'){
        state.settingsQuery=el.value;
        $('settings-results').innerHTML=settingsMatches();
    }else if(el.id==='catalog-query'){
        state.toolQuery=el.value;
        const next=document.createElement('template');
        next.innerHTML=renderTools();
        const field=next.content.querySelector('#catalog-query');
        if(field){
            let sibling=el.nextSibling;
            while(sibling){const n=sibling.nextSibling;sibling.remove();sibling=n;}
            while(field.nextSibling)$('page').append(field.nextSibling);
        }
    }
});
$('drawer-search').addEventListener('input',renderDrawer);
if(state.route==='SETTINGS'&&state.settings!=='ROOT')state.settingsStack.push(state.settings);
if(Object.hasOwn(dialogs,Q.get('sheet'))){state.sheet=Q.get('sheet');state.drawer=false;}
drawPage();
renderSheet();

/* Native Compose samples PressInteraction.pressPosition; this offline projection
 * only mirrors that visible state, and never captures pointer or drag input. */
document.addEventListener('pointerdown',event=>{
    const glass=event.target.closest('.composer,.card,.bottom-sheet');
    if(!glass||document.body.dataset.theme!=='light')return;
    const bounds=glass.getBoundingClientRect();
    const x=Math.max(0,Math.min(100,(event.clientX-bounds.left)/Math.max(1,bounds.width)*100));
    const y=Math.max(0,Math.min(100,(event.clientY-bounds.top)/Math.max(1,bounds.height)*100));
    glass.style.setProperty('--sy-touch-x',x.toFixed(1)+'%');
    glass.style.setProperty('--sy-touch-y',y.toFixed(1)+'%');
},{passive:true});
