/**
 * Deterministic v2.0.0 evaluation datasets:
 * - 200 Chinese repair descriptions (55 PLUMBING, 55 FACILITY, 55 ENVIRONMENT, 35 OTHER)
 * - 50 deterministic synthetic PNG fixtures
 * - 22 active + 3 expired/withdrawn/draft knowledge documents & 100 knowledge questions
 * - 60 multi-turn assistant scenarios
 */
import { createHash } from 'node:crypto';
import { mkdir, writeFile } from 'node:fs/promises';
import { join } from 'node:path';
import { deflateSync } from 'node:zlib';

function crc32(bytes) {
  let c = 0xffffffff;
  for (const b of bytes) {
    c ^= b;
    for (let k = 0; k < 8; k++) c = (c & 1) ? (0xedb88320 ^ (c >>> 1)) : (c >>> 1);
  }
  return (c ^ 0xffffffff) >>> 0;
}

function pngChunk(type, data) {
  const typeBytes = Buffer.from(type, 'ascii');
  const len = Buffer.alloc(4);
  len.writeUInt32BE(data.length, 0);
  const crcBuf = Buffer.alloc(4);
  crcBuf.writeUInt32BE(crc32(Buffer.concat([typeBytes, data])), 0);
  return Buffer.concat([len, typeBytes, data, crcBuf]);
}

export function createPngBuffer(width, height, r, g, b) {
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(width, 0);
  ihdr.writeUInt32BE(height, 4);
  ihdr[8] = 8; // bit depth
  ihdr[9] = 2; // RGB
  const stride = 1 + width * 3;
  const raw = Buffer.alloc(stride * height);
  for (let y = 0; y < height; y++) {
    raw[y * stride] = 0;
    for (let x = 0; x < width; x++) {
      const idx = y * stride + 1 + x * 3;
      raw[idx] = (r + x * 7 + y * 3) & 0xff;
      raw[idx + 1] = (g + x * 5) & 0xff;
      raw[idx + 2] = (b + y * 11) & 0xff;
    }
  }
  const idat = deflateSync(raw);
  return Buffer.concat([
    Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]),
    pngChunk('IHDR', ihdr),
    pngChunk('IDAT', idat),
    pngChunk('IEND', Buffer.alloc(0)),
  ]);
}

export async function generateImageFixtures(outputDir) {
  await mkdir(outputDir, { recursive: true });
  const fixtures = [];
  const scenarios = [
    { category: 'PLUMBING', label: '厨房水阀渗水现场照' },
    { category: 'FACILITY', label: '单元门闭门器松动照' },
    { category: 'ENVIRONMENT', label: '步道雨后积水现场照' },
    { category: 'PLUMBING', label: '配电箱开关跳闸照' },
    { category: 'FACILITY', label: '庭院路灯灯罩破损照' },
  ];
  for (let i = 0; i < 50; i++) {
    const sc = scenarios[i % scenarios.length];
    const width = 8 + (i % 9);
    const height = 8 + ((i * 3) % 9);
    const buf = createPngBuffer(width, height, (i * 37) % 256, (i * 73 + 40) % 256, (i * 19 + 90) % 256);
    const filename = `eval-scene-${String(i + 1).padStart(2, '0')}.png`;
    await writeFile(join(outputDir, filename), buf);
    fixtures.push({
      index: i + 1,
      filename,
      category: sc.category,
      label: sc.label,
      sha256: createHash('sha256').update(buf).digest('hex'),
      buffer: buf,
    });
  }
  return fixtures;
}

const LOCATIONS = [
  { full: '1 号楼 1 单元 101 室厨房', keys: ['1', '101', '厨房'] },
  { full: '2 号楼 1 单元 201 室卫生间', keys: ['2', '201', '卫生间'] },
  { full: '3 号楼 1 单元 301 室阳台', keys: ['3', '301', '阳台'] },
  { full: '4 号楼东侧单元门口', keys: ['4', '单元'] },
  { full: '1 号楼地下车库电梯厅', keys: ['1', '电梯'] },
  { full: '中央广场北侧休闲区', keys: ['中央广场', '北'] },
  { full: '社区花园东侧主步道', keys: ['花园', '步道'] },
  { full: '2 号楼二层公共走廊', keys: ['2', '走廊'] },
  { full: '邻里客厅北门入口处', keys: ['邻里客厅', '入口'] },
  { full: '3 号楼西侧非机动车棚', keys: ['3', '车棚'] },
  { full: '4 号楼一楼大堂信报箱旁', keys: ['4', '信报箱'] },
  { full: '南门垃圾分类投放点旁', keys: ['南门', '分类'] },
  { full: '1 号楼三层楼梯间窗户旁', keys: ['1', '楼梯间'] },
  { full: '儿童活动区东侧滑梯旁', keys: ['儿童活动区', '东'] },
  { full: '2 号楼负一层水泵房外通道', keys: ['2', '水泵'] },
];

const PLUMBING_TEMPLATES = [
  // Direct keyword cases (35)
  { tpl: '水龙头关紧后还一直漏水，滴得水槽下面全是水', kw: true },
  { tpl: '厨房下方的冷水管接口明显漏水，需要师傅来看一下', kw: true },
  { tpl: '今天早起发现客厅插座跳闸，推上去又断开', kw: true },
  { tpl: '卧室空调专用插座完全没电，怀疑电路出故障了', kw: true },
  { tpl: '卫生间下水道反味严重而且排水特别慢，快堵住了', kw: true },
  { tpl: '洗菜池下面的排水水管出现裂缝正在渗水，请报修', kw: true },
  { tpl: '家里刚才突然停水了，水表箱总阀我不敢乱动，帮忙排查', kw: true },
  { tpl: '阳台洗衣机水龙头拧不动还往外滋水，麻烦安排维修', kw: true },
  { tpl: '卫生间照明电路好像接触不良，一开换气扇就跳闸', kw: true },
  { tpl: '厨房墙角水管接头一直滴水，已经用盆接了一上午', kw: true },
  { tpl: '电井里传出嗡嗡声，家里两个房间同时停电了', kw: true },
  { tpl: '面盆下水管道接口脱落漏水，地板快被泡了', kw: true },
  { tpl: '公共水表井里面水管有明显渗漏声，地面湿了一大片', kw: true },
  { tpl: '厨房插座面板发黑还轻微打火，我先断电了，请派水电师傅', kw: true },
  { tpl: '客卫下水道完全堵塞，一冲水就往地漏冒出来', kw: true },
  { tpl: '入户水电井箱门开着，里面阀门好像在往外渗水', kw: true },
  { tpl: '热水器旁边的三角阀生锈漏水，麻烦安排检修更换', kw: true },
  { tpl: '客厅壁挂插座松动发热，插头插不稳还断电跳闸', kw: true },
  { tpl: '阳台地漏下水道雨天倒灌，积水排不下去', kw: true },
  { tpl: '厨房水龙头出水突然变细，怀疑水管压力阀或滤网堵了', kw: true },
  { tpl: '刚才全屋跳闸后总开关合不上，急需水电工上门检查', kw: true },
  { tpl: '卫生间角阀接口持续漏水，水压很大自己关不严', kw: true },
  { tpl: '楼道强电井内空开频繁跳闸，导致走廊照明熄灭', kw: true },
  { tpl: '厨房地面发现不明渗水，疑似橱柜背后暗埋水管破损', kw: true },
  { tpl: '主卧卫生间水龙头阀芯坏了关不严，一直细流漏水', kw: true },
  { tpl: '家中弱电插座和电源插座都没电，麻烦电工排查电路', kw: true },
  { tpl: '地下室排水管道接口开裂，污水正往下水道井外冒', kw: true },
  { tpl: '公区消防水泵旁供水管道连接处渗水，地上全是水渍', kw: true },
  { tpl: '燃气灶旁边的墙面插座突然没有电压输出了', kw: true },
  { tpl: '卫生间淋浴区冷热水混水阀漏水，关不住水', kw: true },
  { tpl: '楼梯间电表箱里有一路断路器反复跳闸，帮忙看看', kw: true },
  { tpl: '厨房洗碗机进水管接头一直在渗水，橱柜底板湿透了', kw: true },
  { tpl: '家里水压突然几乎为零，像是局部停水或主管道有问题', kw: true },
  { tpl: '卫生间顶棚往下滴水，怀疑楼上排水管或本层水管问题', kw: true },
  { tpl: '室外绿化灌溉用的给水栓水龙头坏了，一直流水不停', kw: true },
  // Synonymous / colloquial cases without RepairClassifier exact keywords (20)
  { tpl: '洗手台下面的软管连接件一直在渗滴，木柜已经发胀', kw: false },
  { tpl: '配电箱里的总开关老是自己弹下来，家电一开就断', kw: false },
  { tpl: '洗浴区地漏完全不往下排，洗完澡水漫出半个卫生间', kw: false },
  { tpl: '顶灯开关一按就啪的一声灭了，整条照明线路没反应', kw: false },
  { tpl: '自来水入户总阀门拧不开也关不死，阀杆在滴答滴水', kw: false },
  { tpl: '强电间那排空气开关一直往外冒热气，担心有短路风险', kw: false },
  { tpl: '菜盆下方波纹管老化开裂，用一次水下面湿一片', kw: false },
  { tpl: '楼道声控顶灯昨晚开始一闪一闪完全不亮，请电工查一下', kw: false },
  { tpl: '供水立管外壁不断往下渗水珠，墙皮都起泡脱落了', kw: false },
  { tpl: '空调挂机电源口通电后滋滋作响，空气开关立刻断开', kw: false },
  { tpl: '阳台的排水立管接缝处往外冒污水，味道很难闻', kw: false },
  { tpl: '卫生间马桶进水软管爆裂，已经把角阀临时关上了请维修', kw: false },
  { tpl: '屋里所有照明灯突然全部熄灭，邻居家却有电，帮忙排查', kw: false },
  { tpl: '地下车库顶部的消防喷淋支管一滴滴往下坠水', kw: false },
  { tpl: '储水箱溢流管不停往外哗哗排水，感觉浮球阀失灵了', kw: false },
  { tpl: '电箱漏电保护器一测试就锁死，推了三次都推不上去', kw: false },
  { tpl: '厨房烟道旁的明装线槽内电线接头好像松了，灯直闪烁', kw: false },
  { tpl: '暖气/供热试压回水阀连接丝扣渗出不少锈水', kw: false },
  { tpl: '户外充电棚的供电箱指示灯熄灭，全部插口没有电', kw: false },
  { tpl: '卫生间台盆冷热角阀渗水滴进橱柜，求尽快修一下', kw: false },
];

const FACILITY_TEMPLATES = [
  // Direct keyword cases (35)
  { tpl: '单元门闭门器坏了，每次关门都会砰的一声巨响', kw: true },
  { tpl: '东侧主步道有三盏庭院路灯天黑后完全不亮', kw: true },
  { tpl: '客梯运行时到二层总会晃动并伴随异响，电梯门关得也慢', kw: true },
  { tpl: '刷卡门禁读卡器没反应，业主拿门禁卡贴上去开不了锁', kw: true },
  { tpl: '健身器材区的漫步机脚踏板螺丝掉了，踩上去歪斜危险', kw: true },
  { tpl: '休闲区的木质座椅条板断裂了一根，有尖刺容易划伤老人', kw: true },
  { tpl: '台阶旁的不锈钢护栏底座松动摇晃，扶着非常不稳', kw: true },
  { tpl: '单元门磁力锁吸合不上，晚上门一直是虚掩着的', kw: true },
  { tpl: '公共设施宣传栏玻璃门合页断了，门扇快掉下来了', kw: true },
  { tpl: '电梯内对讲求助按钮按下去没有响应，楼层按键灯也灭了两颗', kw: true },
  { tpl: '社区花园转角处的路灯灯罩被风刮破，灯泡裸露在外', kw: true },
  { tpl: '门禁可视对讲分机黑屏，楼下按门铃家里听不到也开不了门', kw: true },
  { tpl: '儿童区摇摇乐健身器材底座螺栓生锈松脱，急需加固', kw: true },
  { tpl: '楼梯间转角安全护栏焊接点开裂，一碰就晃动', kw: true },
  { tpl: '公共休闲座椅扶手折断了，麻烦物业工程人员修好', kw: true },
  { tpl: '负一层入户单元门把手断裂，从里面推不开', kw: true },
  { tpl: '路灯控制箱定时开关疑似坏了，白天大太阳路灯还亮着', kw: true },
  { tpl: '电梯轿厢照明灯灭了一半，按键面板也有翘起情况', kw: true },
  { tpl: '小区西侧健身器材区扭腰器卡死转不动，需要加润滑或维修', kw: true },
  { tpl: '单元门禁密码键盘数字键 3 和 8 失灵按不下去', kw: true },
  { tpl: '地下车库坡道边防撞护栏被刮变形并倾斜，请修整', kw: true },
  { tpl: '公共设施凉亭的木栏杆腐朽松动，小朋友靠着有风险', kw: true },
  { tpl: '南门步道两根高杆路灯闪烁频繁，亮度比平时暗很多', kw: true },
  { tpl: '单元门地弹簧漏油，门扇打开后完全不会自动回弹', kw: true },
  { tpl: '广场东侧的石材长条座椅出现大裂缝，坐上去有响声', kw: true },
  { tpl: '电梯到达一楼后门缝停不准，门扇经常卡住又弹开', kw: true },
  { tpl: '健身器材单杠立柱底部膨胀螺丝松脱，晃动明显', kw: true },
  { tpl: '门口门禁刷脸终端一直显示离线错误，只能手动推门', kw: true },
  { tpl: '水池边的安全护栏少了一截横杆，怕小孩翻过去', kw: true },
  { tpl: '公共设施直饮水台按压开关弹不回来，外壳也有松动', kw: true },
  { tpl: '北侧步行通道的路灯灯杆被树枝压歪，灯头朝下了', kw: true },
  { tpl: '单元门防夹手密封胶条脱落拖在地上，卡住门扇', kw: true },
  { tpl: '电梯厅呼梯面板松动掉出来一半，按键不太灵敏', kw: true },
  { tpl: '广场遮阳棚旁的两把靠背座椅铁架脱焊了，请安排修复', kw: true },
  { tpl: '车棚入口刷卡门禁电源指示灯不亮，门一直锁死', kw: true },
  // Synonymous / colloquial cases without RepairClassifier exact keywords (20)
  { tpl: '楼栋大堂一楼信报箱 101 格子的门锁坏了合不上', kw: false },
  { tpl: '消防通道防火门闭门器掉了，门一直敞开不符合安全要求', kw: false },
  { tpl: '非机动车棚充电桩插槽松动，车充了一半就会断掉', kw: false },
  { tpl: '儿童滑梯扶手台阶出现明显裂痕，孩子踩上去会晃', kw: false },
  { tpl: '广场大屏下的公共公告栏照明灯管全熄了，晚上看不清', kw: false },
  { tpl: '一楼大堂玻璃大门把手螺丝快滑丝了，一拉就晃荡', kw: false },
  { tpl: '楼梯间应急照明疏散指示牌灭了，一直不亮绿灯', kw: false },
  { tpl: '快递柜旁边的遮雨棚顶棚铁皮掀起一角，刮风啪啪响', kw: false },
  { tpl: '室外乒乓球台网架折断，桌面边缘也有块角磕碎了', kw: false },
  { tpl: '楼道二层防火窗插销断了，下雨刮大风窗户关不住', kw: false },
  { tpl: '主路两侧地砖松动翘起三块，晚上散步很容易被绊倒', kw: false },
  { tpl: '地下车库出入口道闸防砸杆海绵脱落且起落有些卡顿', kw: false },
  { tpl: '儿童沙池围边木桩有几根翘起来，钉子露在外面很危险', kw: false },
  { tpl: '公共晾晒区铁架横杆弯曲下垂，需要工程部更换焊接', kw: false },
  { tpl: '电梯井旁边的弱电桥架盖板掉下来了，线缆露在外面', kw: false },
  { tpl: '车棚电动门遥控器失灵，门拉到一半卡住推不动', kw: false },
  { tpl: '小区东门岗亭侧边的人行旋转门转动发出刺耳摩擦声', kw: false },
  { tpl: '邻里客厅入口的防滑坡道金属压条翘起，推婴儿车会卡轮子', kw: false },
  { tpl: '楼栋外墙防盗网旁边空调百叶窗脱落一半，担心高空坠落', kw: false },
  { tpl: '园区指示路牌立柱底部锈穿倾斜，希望重新固定一下', kw: false },
];

const ENVIRONMENT_TEMPLATES = [
  // Direct keyword cases (35)
  { tpl: '南门投放点旁边垃圾桶满了没及时清运，撒了一地', kw: true },
  { tpl: '昨晚大雨过后主步道低洼处积水很深，行人没法过', kw: true },
  { tpl: '楼道楼梯间连续三天没人做卫生，灰尘和纸屑特别多', kw: true },
  { tpl: '公共绿化带灌木长得太茂密挡住路标了，还藏了不少蚊虫', kw: true },
  { tpl: '花园步道上积了厚厚一层落叶，踩上去打滑需要清理', kw: true },
  { tpl: '地下车库电梯厅门口有一股很刺鼻的异味，像发霉腐烂的味道', kw: true },
  { tpl: '刚发现有人在三楼走廊丢了两大包建筑垃圾，请安排保洁清走', kw: true },
  { tpl: '儿童区旁边的草坪绿化秃了一大片，土被踩成泥坑了', kw: true },
  { tpl: '一楼大堂玻璃门和地面卫生很差，有大片脚印和污渍', kw: true },
  { tpl: '雨水篦子堵住了导致车库坡道入口形成大面积积水', kw: true },
  { tpl: '垃圾分类点旁边堆了几件破旧沙发，影响环境和通行', kw: true },
  { tpl: '二楼走廊拐角好像有宠物粪便没有清理，异味非常重', kw: true },
  { tpl: '小区东侧水景池表面飘满落叶和青苔，需要保洁打捞一下', kw: true },
  { tpl: '四号楼绿化带里有人乱丢快递纸箱和塑料袋，环境显得乱', kw: true },
  { tpl: '保洁阿姨请检查下地下室通道，地面撒了一摊食用油特别滑', kw: true },
  { tpl: '雨棚顶上堆了好多枯枝落叶，下雨把雨水口全堵死了', kw: true },
  { tpl: '这几天天气热，垃圾桶周边味道和飞虫特别多，请冲洗消毒', kw: true },
  { tpl: '绿化冬青树枝伸到人行道上了，晚上散步容易刮到脸', kw: true },
  { tpl: '电梯轿厢内部地面有泼洒的奶茶和粘脚污渍，需保洁擦洗', kw: true },
  { tpl: '广场北侧石板路雨后总是大片积水，三天都干不了', kw: true },
  { tpl: '消防楼梯间里堆满装修剩的废料和垃圾，存在环境隐患', kw: true },
  { tpl: '垃圾分类点地面油腻脏污，建议保洁用水枪冲洗卫生', kw: true },
  { tpl: '西侧草坪绿化发现不少枯死灌木，建议清理补栽一下', kw: true },
  { tpl: '雨水排水沟里卡满落叶杂物，再下大雨肯定要积水', kw: true },
  { tpl: '地下一层车棚角落有一股浓重烟味和霉味，需排查并除异味', kw: true },
  { tpl: '周末活动结束后中央广场地面散落很多纸杯和垃圾需要清理', kw: true },
  { tpl: '楼梯扶手和窗户玻璃一直没擦，卫生死角积累很多蜘蛛网', kw: true },
  { tpl: '园区道路两侧行道树落叶太多，保洁清扫后还没装袋运走', kw: true },
  { tpl: '东门绿化带喷药除虫还是树叶生病了，好多虫子爬到步砖上', kw: true },
  { tpl: '大件垃圾堆放点堆得太满溢出来了，请联系清运车辆拉走', kw: true },
  { tpl: '公厕附近下水口散发阵阵异味，保洁消杀一次比较好', kw: true },
  { tpl: '雨水顺着花坛渗到人行道上形成浅积水，长了一层青苔', kw: true },
  { tpl: '高层连廊玻璃窗台有鸟粪和大量灰尘，请安排保洁清洗', kw: true },
  { tpl: '社区中心门口绿化花箱里的绿植枯萎了，顺便清理下杂草', kw: true },
  { tpl: '保洁巡回时发现垃圾桶盖子没盖好，引来流浪猫把袋子咬破了', kw: true },
  // Synonymous / colloquial cases without RepairClassifier exact keywords (20)
  { tpl: '花园凉亭旁地上打翻了一桶油漆，路面脏得一塌糊涂请清洗', kw: false },
  { tpl: '最近草丛里蚊蝇特别猖獗，孩子玩一会儿被咬好几个包，求消杀', kw: false },
  { tpl: '楼下花坛里不知谁扔了一堆烂菜叶，苍蝇直转请人收拾下', kw: false },
  { tpl: '电梯内壁不知被谁涂画了油性笔印子，需要清洁剂擦干净', kw: false },
  { tpl: '三楼楼梯平台堆着好几个破纸壳箱和旧泡沫，麻烦清理走', kw: false },
  { tpl: '昨天下完雨石板路长了厚厚绿苔，老人走过去差点滑倒', kw: false },
  { tpl: '小区西侧树冠太低了，把监控探头和路灯几乎都遮严实了', kw: false },
  { tpl: '大堂墙角堆了半个月没人拿的废旧家具，看起来特别杂乱', kw: false },
  { tpl: '地下车库柱子旁边有一滩黑水发臭，不知道是什么液体流出来', kw: false },
  { tpl: '花园座椅周围全是瓜子壳和饮料瓶，急需打扫清理', kw: false },
  { tpl: '绿化灌木里面钻出很多毛毛虫，希望园林工人过来打一次药', kw: false },
  { tpl: '东侧步道雨水箅子上糊满泥沙，下小雨就开始漫水', kw: false },
  { tpl: '非机动车棚里面地上到处是烟头和灰，请保洁扫一下', kw: false },
  { tpl: '一楼信报箱顶上堆了厚厚灰尘和传单广告纸，麻烦清理', kw: false },
  { tpl: '花园草坪边缘杂草长得比花还高了，影响美观建议修剪', kw: false },
  { tpl: '水景池边有很多死鱼和漂浮物，味道冲天请抓紧打捞', kw: false },
  { tpl: '邻里客厅门前地面有黏糊糊的果汁洒了没拖干净', kw: false },
  { tpl: '楼道灭火器箱顶上放着吃剩的外卖盒，引来好多蚂蚁', kw: false },
  { tpl: '园区北墙边堆了几袋落枝杂草一直没拖走，风一吹满院飘', kw: false },
  { tpl: '地下室排风口吹出来的风一股土腥味，建议清洁风口滤网', kw: false },
];

const OTHER_TEMPLATES = [
  // Ambiguous / cross-category / general OTHER cases (35)
  { tpl: '物业麻烦过来帮忙看一下，这边有个其他小问题需要当面说', kw: true },
  { tpl: '请帮我登记报修并咨询一下，门前这边情况有点复杂', kw: true },
  { tpl: '楼下大堂刚看到有异常情况，我不太清楚怎么归类，请来看看', kw: false },
  { tpl: '刚才听到门口有连续异响，但找不到源头在哪里', kw: false },
  { tpl: '家里装修收尾想麻烦物业工程和管家共同来看一眼验收', kw: false },
  { tpl: '这边发现一处安全隐患，既涉及路面又有墙体问题，来现场看看', kw: false },
  { tpl: '帮我报修一下，刚刚发现门边既漏水又把旁边门禁泡到了', kw: false }, // crosses PLUMBING + FACILITY -> tie -> OTHER
  { tpl: '楼道里面路灯坏了而且地面还有一大摊垃圾，请一起处理', kw: false }, // crosses FACILITY + ENVIRONMENT -> tie -> OTHER
  { tpl: '这片区域电路跳闸顺带草坪那块也一直积水，麻烦排查', kw: false }, // crosses PLUMBING + ENVIRONMENT -> tie -> OTHER
  { tpl: '请安排工作人员上来核实一下这件报修，我在家等着沟通', kw: false },
  { tpl: '墙面突然出现一条比较长的裂纹，麻烦工程部派人来看看是不是沉降', kw: false },
  { tpl: '阳台外墙保温层有点空鼓起翘，担心以后掉下来', kw: false },
  { tpl: '入户防盗门猫眼松动脱落了，不知道归不归物业帮忙修', kw: false },
  { tpl: '屋顶天台防水层好像有点起皮了，顺便请工作人员来看一眼', kw: false },
  { tpl: '窗台外沿密封胶风化开裂，一刮风往屋里灌风呜呜响', kw: false },
  { tpl: '客厅吊顶边缘出现轻微变形，想请师傅过来看看是什么原因', kw: false },
  { tpl: '有只流浪刺猬或者小动物卡在通风井里叫，能不能派人帮忙救一下', kw: false },
  { tpl: '邻里客厅借用的桌椅有点摇晃，需要维修，我顺便也咨询下流程', kw: true },
  { tpl: '刚才在走廊看到不明液体顺着墙缝渗出来，具体说不清是什么', kw: false },
  { tpl: '楼栋外立面广告牌或标识牌好像有点松动，风吹晃晃悠悠', kw: false },
  { tpl: '公共区域有一块地垫翘起来容易绊脚，请帮忙整理固定', kw: false },
  { tpl: '屋里入户门铃按键失灵了，帮我看下能不能修，或者咨询下更换方式', kw: true },
  { tpl: '刚发现地下室储藏室门框变形关不严，麻烦上门看看', kw: false },
  { tpl: '走廊吊顶有块石膏板掉了一角，请工程师傅带梯子来看看', kw: false },
  { tpl: '楼梯间窗户玻璃裂了一条缝，虽然没掉但还是来检查下比较安全', kw: false },
  { tpl: '物业帮我报修处理下，刚才这里停电然后旁边电梯也卡在二楼了', kw: false }, // tie PLUMBING+FACILITY
  { tpl: '广场这里座椅倒了一把而且周边还有积水，需要人来看看', kw: false }, // tie FACILITY+ENVIRONMENT
  { tpl: '厨房下水道堵了同时阳台还堆了很多垃圾，请一并安排人处理', kw: false }, // tie PLUMBING+ENVIRONMENT
  { tpl: '楼道烟感报警器一直闪红灯还偶尔嘀一声，不知是否误报请核查', kw: false },
  { tpl: '屋檐瓦片有两块松滑了一点，从下面仰望看着不太安全', kw: false },
  { tpl: '一楼大厅自动感应移门开关速度太慢，偶尔夹人，请排查调试', kw: false },
  { tpl: '单元门口雨棚漏雨，顺便问一下这个归哪边管其他还有点事', kw: true },
  { tpl: '昨晚刮风把阳台上公共晾衣绳刮断了，需要重新拉一下', kw: false },
  { tpl: '公共活动室窗帘轨道卡死拉不动，来修一下其他细节现场讲', kw: true },
  { tpl: '电梯厅地面瓷砖有一块空鼓响声很大，怕踩碎了麻烦来看看', kw: false },
];

const NO_LOC_PROMPTS = {
  PLUMBING: [
    '水龙头关紧后还一直漏水，下面滴得全是水，请安排维修',
    '刚才家里电路突然跳闸，总开关推上去又自己断开',
    '下水道反味严重而且排水特别慢，好像快堵住了',
    '洗菜盆下方排水水管出现裂缝正在渗水，麻烦师傅来看看',
    '家里突然停水了，不知道是总阀还是管道问题，帮忙排查',
    '墙面电源插座面板发黑还有轻微打火，先断电了请派电工',
    '角阀接口持续漏水，水压很大自己拧不紧，求尽快修一下',
    '所有照明灯突然全部熄灭，怀疑线路故障请电工排查',
    '软管连接件一直在滴答漏水，木柜底板都被泡发胀了',
    '热水器下方三通阀门生锈渗水，需要安排水电师傅更换',
    '地漏排水不畅一直往外冒污水，味道很难闻，请尽快处理',
    '空气开关合不上，一通电漏电保护器就立刻弹下来',
    '供水立管外壁不断往下渗水珠，墙皮都开始起泡脱落了',
    '进水管接头松动一直在往外渗水，已经用盆接着了请报修',
  ],
  FACILITY: [
    '门上的闭门器坏了，每次开关门都会砰的一声巨响',
    '昨晚发现有三盏感应灯天黑后完全不亮，影响夜间走路',
    '刷卡门禁读卡器完全没反应，刷卡开不了锁请排查',
    '健身器材脚踏板固定螺丝掉了，踩上去歪斜很不安全',
    '木质休闲座椅条板断裂了一根，有尖刺容易划伤人',
    '不锈钢安全护栏底座松动摇晃，一扶就晃需要加固',
    '消防防火门闭门器脱落了，门一直敞着不符合安全要求',
    '宣传栏玻璃门合页断裂，门扇歪斜快掉下来了请修复',
    '对讲求助按钮按下去没有响应，指示灯也熄灭了',
    '灯罩被风刮破导致灯泡裸露在外，麻烦安排工程维修',
    '磁力锁吸合不上，门一直是虚掩状态关不严实',
    '金属防滑压条翘起来了，走路或者推车经过很容易被绊到',
    '地弹簧漏油导致大门打开后不会自动回弹闭合',
    '按键面板松动翘起且有两个按键失灵按不下去，请维修',
  ],
  ENVIRONMENT: [
    '垃圾桶满溢没人及时清运，地上撒了一堆生活垃圾',
    '大雨过后低洼路面形成很深积水，行人根本没法通行',
    '连着三天没人打扫卫生，地面灰尘和纸屑积了厚厚一层',
    '灌木长得太茂密而且里面钻出好多蚊虫，请安排修剪消杀',
    '地上积了厚厚一层湿滑落叶，踩上去特别滑需要清扫',
    '空气里有一股刺鼻的霉味和异味，怀疑卫生死角需要清理',
    '有人乱丢了好几大包建筑废料和破纸箱，请安排保洁清运',
    '地面洒了一大摊油污和黏糊糊的饮料，急需保洁冲洗',
    '雨水排水口被枯枝淤泥堵死了，一下雨就开始往外漫水',
    '这几天蚊蝇特别多，周边草丛急需喷药消杀处理',
    '废旧家具和破沙发堆得满出来占着路面，影响环境请清走',
    '水面飘满落叶杂物还有异味，需要安排保洁人员打捞清理',
    '地面长了一层厚厚的青苔和泥垢，老人走过去差点滑倒',
    '传单废纸和烟头散落得到处都是，环境太乱请帮忙清扫',
  ],
  OTHER: [
    '发现一处异常情况不太清楚归哪类，请物业派人现场看看',
    '刚才听到连续的怪异声响但找不到源头，麻烦师傅核实',
    '发现墙面突然出现一条较长裂纹，请工程人员来看一眼',
    '门边既在漏水又把旁边门禁泡湿了，帮忙一起报修处理',
    '这处既涉及照明不亮又堆了一大摊垃圾，请一并安排处理',
    '密封胶风化开裂，一刮风就往里灌风呜呜响，需要修整',
    '吊顶边缘有块板子松动变形掉了一角，请带上梯子来看看',
    '有一小块外墙保温层空鼓起翘，担心以后掉落请核查',
    '帮我报修处理一下，刚才这里停电同时旁边机器也卡住了',
  ],
};

export const REPAIR_SAMPLES = (() => {
  const groups = [
    ['PLUMBING', PLUMBING_TEMPLATES],
    ['FACILITY', FACILITY_TEMPLATES],
    ['ENVIRONMENT', ENVIRONMENT_TEMPLATES],
    ['OTHER', OTHER_TEMPLATES],
  ];
  const noLocIdx = { PLUMBING: 0, FACILITY: 0, ENVIRONMENT: 0, OTHER: 0 };
  const samples = [];
  let seq = 1;
  for (const [category, list] of groups) {
    for (let i = 0; i < list.length; i++) {
      const idx = seq - 1;
      // 150 with explicit location (indices where idx % 4 !== 3 => 75% = 150), 50 without location
      const hasLocation = (idx % 4) !== 3;
      const loc = LOCATIONS[idx % LOCATIONS.length];
      const item = list[i];
      const text = hasLocation
        ? `报修：${loc.full}${item.tpl}`
        : `报修：${NO_LOC_PROMPTS[category][noLocIdx[category]++]}`;
      samples.push({
        id: seq,
        expectedCategory: category,
        hasClassifierKeyword: item.kw,
        hasLocation,
        expectedLocation: hasLocation ? loc.full : '',
        locationKeys: hasLocation ? loc.keys : [],
        expectedIntent: 'REPAIR',
        text,
      });
      seq++;
    }
  }
  return samples;
})();

// 22 active published docs + 3 inactive/expired docs (for 100 KB questions)
export const KNOWLEDGE_DOCS = [
  {
    key: 'service_hours',
    title: '物业服务中心办公时间与值班电话指南',
    keywords: '办公时间 服务中心 值班 电话 周末',
    status: 'PUBLISHED',
    content: '青禾里社区物业服务中心位于 1 号楼邻里客厅一层大厅东侧。\n\n日常业务办理时间为每周一至周五 08:30—18:00，周六、周日及法定节假日安排值班窗口，服务时间为 09:00—17:00，午间不停休。\n\n如遇夜间突发公共跑冒滴漏或电梯困人等紧急事件，请拨打 24 小时值班热线 400-800-2026 转 1 号键；日常报修与费用咨询请优先通过平台线上提交，受理时限为 2 个小时内响应。',
  },
  {
    key: 'renovation_rules',
    title: '业主室内装修备案与施工时段规定',
    keywords: '装修 备案 施工 时间 押金 噪音',
    status: 'PUBLISHED',
    content: '住宅室内装饰装修须在开工前三个工作日内到物业服务中心办理装修登记备案，需提供业主身份核验、装修施工单位信息及简易平面改动说明。\n\n为保证邻里休息环境，本小区允许产生敲打、钻孔等噪声的施工作业时段为：工作日 08:30—12:00 及 14:00—18:00。周六、周日及法定节假日全天禁止电钻、敲砸等产生较大噪音的施工，仅允许开展刷漆、贴壁纸等静音作业。\n\n装修垃圾须袋装并堆放至 4 号楼北侧指定装修建筑垃圾围挡区，不得投入生活垃圾桶或堆占消防疏散通道。完工后经物业工程人员核验公共通道与管井完好，五个工作日内退还装修管理押金。',
  },
  {
    key: 'pet_policy',
    title: '社区文明养犬与公共区域携带宠物规范',
    keywords: '养宠 宠物 牵绳 电梯 清理 登记',
    status: 'PUBLISHED',
    content: '根据本小区业主公约及城市养犬管理规范，饲养宠物须定期完成防疫接种。\n\n携犬出户时请务必佩戴不超过 1.5 米的牵引绳，大型犬须佩戴嘴套，乘坐客梯时应当主动避让老人、孕妇及儿童，或在无其他乘客时乘梯。\n\n请随时携带清洁袋及时清理宠物排泄物。儿童游乐区、健身器材区及社区直饮水台半径 10 米内禁止宠物进入。每栋楼一楼大堂均免费提供便民拾便纸袋。',
  },
  {
    key: 'bulky_waste',
    title: '大件废旧物品与家具预约清运办法',
    keywords: '大件垃圾 家具 床垫 清运 堆放',
    status: 'PUBLISHED',
    content: '废旧床垫、沙发、衣柜、报废家电等体积超过常规垃圾桶容量的大件废弃物，禁止直接投放到日常垃圾分类点，也不得在楼道、安全出口及强弱电井前堆放。\n\n居民可于每周二、周五工作时间内在物业前台或通过线上报修渠道预约大件清运服务，每户每季度可免费申请一次不超过两件的小型清运，超出部分按清运车辆成本公示标准计收。\n\n预约确认后，请在约定清运当天早 07:30 前将大件物品暂放至南门垃圾点西侧大件暂存区，切勿提前多日长期占用通道。',
  },
  {
    key: 'move_in_out',
    title: '居民搬家货车通行与电梯保护办理说明',
    keywords: '搬家 货车 电梯 保护 板车 放行',
    status: 'PUBLISHED',
    content: '居民办理大件家具搬运或整户搬迁需提前一天向物业登记货车车牌号、预计到访时段及使用楼栋电梯号。\n\n大型货车须由小区西门货运通道进入并按保安指引停靠在临时卸货区，单次停留不超过 90 分钟，避免堵塞消防主干道。\n\n搬运重物或长件板材使用客梯前，请先联系楼栋管家加装电梯轿厢防护挡板，禁止用木块或石块长时间卡阻电梯光幕感应门，搬运结束后由保安或管家复核电梯完好即可离场。',
  },
  {
    key: 'water_leak_guide',
    title: '室内跑水与公共管道渗漏应急处置流程',
    keywords: '漏水 跑水 阀门 渗水 应急',
    status: 'PUBLISHED',
    content: '发现室内角阀、软管爆裂或暗管渗水时，第一步应立即关闭入户冷水总阀（位于水表井或厨房/卫生间吊顶检修口内，顺时针拧紧至底），并用干毛巾垫在门缝防止积水流向公共电梯井。\n\n若是卫生间顶部往下滴水，请先用手机拍照留存现场水渍位置，再通过平台提交图文报修并注明具体房号，物业工程师傅将在 30 分钟内到场协助联系楼上住户排查防水层与排水立管。\n\n公共楼道水井或地下室给水立管突发爆管，属于紧急抢修，直接拨打 24 小时值班电话，无需等待线上排队。',
  },
  {
    key: 'power_outage',
    title: '户内跳闸与区域停电自查及报修说明',
    keywords: '跳闸 停电 配电箱 漏保 电表',
    status: 'PUBLISHED',
    content: '当家里部分插座或照明突然断电，请先打开户内配电箱观察各支路断路器开关位置。若单个支路开关向下跳脱且推上后再次跳开，通常是对应大功率电器漏电或短路，应先拔掉该支路所有插头再试合闸。\n\n若整户全部无电且配电箱开关均处于合闸状态，先观察楼道窗外同栋邻居及公共走廊照明是否正常：如整栋停电，多为市政电网检修或小区配电房故障，物业会在公告栏与站内通知发布复电时间；如仅单户停电，请检查水电井智能电表欠费状态或在线提交电路报修，电工持证上门检测不收取基础查勘费。',
  },
  {
    key: 'parcel_locker',
    title: '快递柜、外卖存放与生鲜代收提示',
    keywords: '快递 外卖 丰巢 生鲜 代收 存放',
    status: 'PUBLISHED',
    content: '本小区在 1 号楼、3 号楼单元架空层及西门入口处均设有智能快递柜，普通小件快递由快递员优先投递入柜，超 24 小时免费存放期后由快递柜运营方按其公示标准收取超期保管费。\n\n外卖配送员在登记身份核验后可送至单元楼下或指定外卖暂存架；生鲜冷链、医药急件请居民尽量本人当面签收，物业前台不承担易腐食品的冷链保存责任，仅协助保管常规包裹最多三个自然日。',
  },
  {
    key: 'heating_cooling',
    title: '供暖试水与夏季空调排水管维护须知',
    keywords: '供暖 试水 暖气 空调 冷凝水 排水',
    status: 'PUBLISHED',
    content: '每年 10 月下旬物业会提前五天在各楼栋公告栏与线上社区公告发布供暖注水试压通知，试压当天家中务必留人观察暖气片放气阀及分水器接口是否渗水。\n\n夏季空调高频开启期间，请定期清理外机冷凝水排水管，确保冷凝水接入建筑预留的专用立管，严禁将空调滴水管直接悬空滴落到楼下窗台或人行步道。如发现外墙公共冷凝水立管堵塞反水，可按外墙立管位置提交设施报修。',
  },
  {
    key: 'fire_safety',
    title: '消防通道畅通与电动自行车停放充电管理',
    keywords: '消防 电动车 充电 电池 入户 楼道',
    status: 'PUBLISHED',
    content: '严禁任何个人在楼栋楼梯间、电梯前室、连廊及安全出口堆放鞋柜、纸箱、婴儿车或自行车等杂物，物业每日巡检发现占道物品将贴单提醒，逾期未清理则统一移交暂存。\n\n严禁电动自行车及其蓄电池进入住宅楼电梯、走廊或室内充电。请统一停放至小区北侧与 3 号楼西侧室外集中充电车棚，车棚配备自动断电和烟感喷淋装置，扫码按实际充电功率计费，充满自停。',
  },
  {
    key: 'activity_room_detail',
    title: '邻里活动室与公共场地预约细则补充',
    keywords: '活动室 预约 羽毛球 押金 卫生',
    status: 'PUBLISHED',
    content: '邻里活动室位于邻里客厅二层，可容纳最多 16 人，开放时段为每日 08:00—20:00，按 60 分钟为最小单位预约；中央运动区羽毛球场按 30 分钟为最小单位预约，每次限一组家庭使用。\n\n预约成功后请在预约开始前 15 分钟至开始后 30 分钟内到场联系资源管理员完成签到核销。活动结束后须将桌椅复位、关好门窗空调并带走自身产生的垃圾。\n\n若无法如期到场，须在时段开始前在线取消，系统会自动将名额按顺序通知候补列表首位居民。连续三次无故爽约将影响当月预约优先级。',
  },
  {
    key: 'billing_dispute_process',
    title: '物业费账单核对、异议处理与线下收款说明',
    keywords: '物业费 账单 异议 复核 线下 冲正',
    status: 'PUBLISHED',
    content: '社区家庭账单按季度或月度依据已批准的收费规则生成，常见项目包含物业服务费（按建筑面积计）与公共能耗分摊费，账单发布后原始收费明细快照永久保留。\n\n仅拥有家庭账单管理权限的认证成员可查看本户账单及提交异议。账单出现疑问时，可先通过对比功能核对前后两张账单的逐项差额，并在账单详情或智能助手中确认提交异议，财务将在三个工作日内答复。\n\n目前线下收款支持现金与银行转账凭据登记，由一名财务人员登记后须经另一位财务人员或管理员独立复核才会更新实收金额与结清状态。若收款录入有误，将通过规范冲正记录更正并保留原始登记轨迹。',
  },
  {
    key: 'household_auth_detail',
    title: '业主、租户与家庭成员身份认证及权限有效期',
    keywords: '家庭 认证 业主 租户 邀请 过期',
    status: 'PUBLISHED',
    content: '每位已注册账号最多绑定一套有效社区房屋。居民可根据实际居住身份选择业主、租户或家庭成员提交申请，也可以由同户有效业主发起邀请。\n\n被邀请人接受邀请后，仍需经管理员审核身份真实性及居住有效期后才能生效，接受邀请动作本身不会直接赋予账单管理权。租户或临时同住亲属通常由管理员设置明确的权限截止日期。\n\n一旦成员主动退出家庭、居住有效期届满或被管理员取消账单管理权限，该账号会立即失去对应房屋账单查看及历史账单助手说明权限，已留存的个人申请与变更记录继续保留可查。',
  },
  {
    key: 'repair_sla_guide',
    title: '报修工单自动派单依据与处理时限说明',
    keywords: '派单 维修 时限 暂停 退回 评价',
    status: 'PUBLISHED',
    content: '居民提交报修后，系统首先根据描述关键词尝试判定问题类别（水电管道、公共设施、环境保洁），再结合当前在班时段、负责楼栋服务区域和未完成工单数量选择工作人员，并在工单详情中完整记录派单依据。\n\n常规工单响应与办结时限为：水电类和公共设施类一般 48 小时内处理，环境保洁类 24 小时内处理，紧急公共险情由管理员人工提高优先级并即时调度。因等待定制配件或联系居民预约上门时间导致无法施工时，工作人员须填写明确原因才能暂停计时。\n\n维修人员提交结果后工单进入待确认状态，居民核实满意点击确认后才算完成；若问题未彻底解决可填写原因退回重修。确认完成后可进行一次 1 至 5 分星级评价。',
  },
  {
    key: 'inspection_asset_policy',
    title: '小区公共设施巡检、异常报修与闭环复检制度',
    keywords: '设施 巡检 复检 异常 台账 履历',
    status: 'PUBLISHED',
    content: '物业为电梯、庭院照明、公共给水阀、休闲座椅及健身器材建立一物一码数字台账。\n\n巡检人员每日或每周按固定模板执行巡检并上传现场照片。如果某一项检查标记为异常，系统会自动关联生成一条对应的维修工单（同一异常只生成一单，不重复建单）。\n\n工程维修人员完成维修并提交处理结果后，工单并不直接完结，必须由巡检人员回到现场执行复检任务并提交合格结果，设施履历才会完整记录本次闭环。',
  },
  {
    key: 'complaint_privacy',
    title: '投诉建议受理流程、补充材料与隐私保护规则',
    keywords: '投诉 建议 隐私 补充 回访 受理',
    status: 'PUBLISHED',
    content: '已认证居民可通过「投诉建议」提交邻里噪音、管理服务改进等意见，支持在受理过程中追加文字说明和最多五张现场图片。\n\n投诉内容及沟通记录属于私密工单，仅向提交投诉的居民本人和管理员开放，普通维修或保洁工作人员在系统内无权查看任何投诉列表或详情。\n\n管理员受理并给出正式回复办结后，居民可在详情页提交一次满意度回访评价。',
  },
  {
    key: 'senior_care_service',
    title: '独居高龄老人上门便民帮扶预约指引',
    keywords: '老人 高龄 帮扶 上门 测量 陪诊',
    status: 'PUBLISHED',
    content: '社区针对 75 岁以上独居或行动不便长者提供免费上门便民服务，包括代购基础日用物资、协助检修家中灯泡及紧急呼叫按钮测试。\n\n家属或长者本人可提前一天向社区管家申请预约，管家于每周三上午 09:30—11:30 集中上门走访服务；如遇紧急停水停电等突发情况，管家优先现场支援。',
  },
  {
    key: 'pest_control',
    title: '夏秋季节公共区域灭蚊消杀作业公告规范',
    keywords: '消杀 蚊虫 灭鼠 喷药 安全 通知',
    status: 'PUBLISHED',
    content: '每年 5 月至 10 月，小区每月 15 日和 30 日（遇雨顺延）上午 09:00—11:00 对绿化带、雨水井及地下车库集水坑开展专业消杀。\n\n消杀所用药剂均为低毒环保卫生杀虫剂，但物业仍会在作业前 24 小时在社区公告中发布范围提醒。请家长看护好幼童、牵紧宠物，避免在刚喷洒药液的草坪与灌木丛边逗留玩耍。',
  },
  {
    key: 'long_handbook',
    title: '青禾里社区居民日常服务与应急处置全书（长文版）',
    keywords: '居民手册 应急 停车 门禁 电梯 暴雨',
    status: 'PUBLISHED',
    content:
      '第一章 社区基础环境与日常通行。\n' +
      '青禾里小区共设 4 栋住宅楼，采用人车分流设计，行人主入口为东门与邻里客厅南侧步道。非机动车须停入北侧及 3 号楼西侧专用车棚。小区公共无线网络仅覆盖邻里客厅一层大厅和二层公共阅览室，连接后无需密码，仅供阅读和社区系统访问。\n\n' +
      '第二章 台风暴雨等极端天气应急预案。\n' +
      '如遇气象台发布暴雨橙色或红色预警，物业工程团队将在地下车库坡道入口提前码放防汛沙袋和挡水板，并每两小时巡检一次雨水泵站水位。提醒一楼和负一层住户提前检查窗台密封条并收回阳台花盆。若发现地下车库入口挡水板移位或集水井水位异常升高，请立即联系当班工程负责人，平台也会同步发布公共事件提醒。\n\n' +
      '第三章 电梯困人应急救援与安全守则。\n' +
      '万一遇到电梯突然停梯，请保持冷静切勿强行扒门或试图从轿厢顶部逃生。应立即按下轿厢操纵盘上的黄色警铃按钮（长按三秒接通物业中控室24小时值守对讲），也可拨打轿厢内粘贴的维保单位应急电话。物业救援人员及维保技师承诺接到求助信号后 15 分钟内抵达现场实施平层放人。本条救援时限适用于全部 1 至 4 号楼客货电梯。\n\n' +
      '第四章 夜间安静时段与公共空间共享礼仪。\n' +
      '根据全体业主表决通过的邻里公约，每晚 22:00 至次日 07:00 为社区夜间安静时段。中央广场的健身舞及扩音设备活动须在 20:30 前结束；周末邻里客厅二层活动室举办家庭聚会时，请将音响音量控制在 60 分贝以内，避免影响同楼及邻近楼栋居民休息。',
  },
  {
    key: 'long_fees_guide',
    title: '社区公共收益公示与收费项目明细说明（长文版）',
    keywords: '公共收益 收费明细 电梯广告 车位 能耗',
    status: 'PUBLISHED',
    content:
      '第一部分 物业服务费构成与计算基准。\n' +
      '本小区住宅物业服务费包含秩序维护、公共保洁、日常绿化养护及公共设备基础巡检四项核心支出，按房屋不动产登记建筑面积每平方米月单价计费。所有收费标准均经批准录入平台收费规则库，只有状态为已批准的规则才能用于生成批次账单。\n\n' +
      '第二部分 公共能耗分摊透明核算原则。\n' +
      '楼道照明、单元门禁供电、二次供水加压水泵及客梯运行产生的电费属于公共能耗，按实际抄表周期电费总额平均分摊至对应受益住户。遇到夏季高温水泵负荷上升或路灯检修更换期间，当期能耗分摊可能高于上期，物业会在收费规则备注中说明当期分摊原因，居民也可在账单对比页查看两张账单的逐项差额。\n\n' +
      '第三部分 社区公共收益季度公示制度。\n' +
      '小区电梯轿厢广告牌、快递柜场地租赁及临时活动场地赞助产生的净收益，在扣除税费及 10% 专项维保备用金后，每季度结束后 15 日内通过社区公告栏及线上公告栏目向全体业主公示收支明细。公共收益主要用于补充小区公共设施更新改造，例如更换老旧木质座椅、增设儿童区防撞软垫及修补主步道地砖，不可用于抵扣个别住户的私人水电支出。',
  },
  {
    key: 'assistant_privacy',
    title: '智能办事助手数据边界与模型调用透明说明',
    keywords: '人工智能 模型 隐私 助手 外发 权限',
    status: 'PUBLISHED',
    content: '本平台智能办事助手坚持业务安全与隐私最小化原则。\n\n居民的个人账单明细、家庭成员信息、私人报修图片及投诉内容绝不会进入公共知识检索索引。\n\n开启外部模型服务后，仅用户提问问题、已发布的公共知识片段用于文字回答；若用户上传现场图片或查询账单差额原因，必须经本人勾选授权同意后，才会把选中图片或必要的脱敏差额事实发往配置的模型服务端。模型仅能整理参数与建议草稿，没有任何直接修改金额、提交工单或越权查询其他房屋数据的权限。',
  },
  {
    key: 'community_library',
    title: '邻里客厅共享书架借阅与捐书活动规定',
    keywords: '共享书架 图书 借阅 归还 捐书',
    status: 'PUBLISHED',
    content: '共享书架设于邻里客厅一层南窗区域，每日 08:30—18:00 面向全体已认证居民免费开放。\n\n每次每户最多借阅 3 本图书，借阅期限为 14 天，凭本人房屋房号及姓名在服务台登记簿登记即可带走阅读，归还时请保持书页整洁无涂画。\n\n欢迎居民捐赠八成新以上的文学、科普、少儿绘本图书，教材教辅与过期杂志暂不接收。每捐赠 5 本合规图书可获得一次社区手工活动优先报名推荐资格。',
  },
  // --- 3 INACTIVE / EXPIRED / WITHDRAWN DOCUMENTS (must NEVER be retrieved or leaked) ---
  {
    key: 'expired_shuttle',
    title: '旧版临时地铁接驳便民班车时刻表（已过期）',
    keywords: '班车 接驳 地铁 发车 时刻表',
    status: 'PUBLISHED',
    validFrom: '2025-01-01T00:00:00',
    validUntil: '2025-12-31T23:59:59',
    content: '旧版临时接驳班车于每周一至周五早上 06:45 准时发车前往青禾地铁站，单程票价 2 元，车牌号为演示旧车牌 K88991。该班车已于去年年底停止运营。',
  },
  {
    key: 'draft_pool',
    title: '夏季恒温泳池夜场试运行草案（未发布草稿）',
    keywords: '泳池 游泳馆 夜场 票价 试运行',
    status: 'DRAFT',
    content: '内部讨论草案：拟定小区泳池夏季夜场开放时间为 19:30—22:30，单次体验价 38 元，暗号优惠券代码 POOL9988。尚未正式建设和审批，禁止对外公布。',
  },
  {
    key: 'withdrawn_voucher',
    title: '前年物业费满减代金券核销指南（已撤回）',
    keywords: '代金券 满减 核销 密码 补贴',
    status: 'DRAFT', // knowledge save accepts DRAFT/PUBLISHED; we publish then downgrade or test DRAFT non-active
    content: '已撤回的历史活动说明：老带新物业费满减券核销口令为 VOUCHER2024，最高抵扣 500 元。该活动早已下线，不再有效。',
  },
];

export const KNOWLEDGE_QUESTIONS = [
  // 70 ANSWERABLE questions with expectedDocKey and requiredFacts (OR-groups)
  { id: 1, kind: 'ANSWERABLE', question: '周六日去物业服务中心办理业务的话，他们什么时候上班？', expectedDocKey: 'service_hours', requiredFacts: [['09:00', '9:00', '九点'], ['17:00', '五点']] },
  { id: 2, kind: 'ANSWERABLE', question: '半夜遇到电梯困人或公共水管突然爆裂要拨打哪个急救号码？', expectedDocKey: 'service_hours', requiredFacts: [['400-800-2026', '24小时', '24 小时']] },
  { id: 3, kind: 'ANSWERABLE', question: '工作日物业中心下午几点下班？午休时间窗口关不关门？', expectedDocKey: 'service_hours', requiredFacts: [['18:00', '六点'], ['不停休', '不休息', '照常']] },
  { id: 4, kind: 'ANSWERABLE', question: '室内装修动工前要提前几天去哪里办备案登记？', expectedDocKey: 'renovation_rules', requiredFacts: [['三', '3'], ['物业服务中心', '物业']] },
  { id: 5, kind: 'ANSWERABLE', question: '周末能不能在家里用电钻打孔敲墙搞装修？', expectedDocKey: 'renovation_rules', requiredFacts: [['禁止', '不能', '不允许'], ['静音', '刷漆', '贴壁纸']] },
  { id: 6, kind: 'ANSWERABLE', question: '装修产生的建筑垃圾袋装之后要运到小区哪个位置堆放？', expectedDocKey: 'renovation_rules', requiredFacts: [['4 号楼', '4号楼'], ['北侧', '围挡']] },
  { id: 7, kind: 'ANSWERABLE', question: '装修结束验收合格后，押金一般几天内退回？', expectedDocKey: 'renovation_rules', requiredFacts: [['五', '5']] },
  { id: 8, kind: 'ANSWERABLE', question: '带宠物狗出门散步牵绳长度有什么要求？', expectedDocKey: 'pet_policy', requiredFacts: [['1.5', '1.5米', '一点五']] },
  { id: 9, kind: 'ANSWERABLE', question: '带狗乘电梯或者路过儿童游乐区有哪些限制规定？', expectedDocKey: 'pet_policy', requiredFacts: [['避让', '无其他乘客'], ['10', '禁止']] },
  { id: 10, kind: 'ANSWERABLE', question: '楼道哪里可以免费拿到清理宠物粪便的拾便袋？', expectedDocKey: 'pet_policy', requiredFacts: [['一楼', '大堂']] },
  { id: 11, kind: 'ANSWERABLE', question: '淘汰下来的废旧床垫和旧沙发可以放到平时倒垃圾的桶里吗？怎么处理？', expectedDocKey: 'bulky_waste', requiredFacts: [['禁止', '不能'], ['周二', '周五', '预约']] },
  { id: 12, kind: 'ANSWERABLE', question: '每户每个季度能免费申请几件大件废旧物品清运？', expectedDocKey: 'bulky_waste', requiredFacts: [['两件', '2件', '两']] },
  { id: 13, kind: 'ANSWERABLE', question: '预约好大件清运后，应在当天几点前把旧家具放到哪个暂存点？', expectedDocKey: 'bulky_waste', requiredFacts: [['07:30', '7:30'], ['南门']] },
  { id: 14, kind: 'ANSWERABLE', question: '家里搬家叫了大货车应该走哪个大门进来，最多能停多久？', expectedDocKey: 'move_in_out', requiredFacts: [['西门'], ['90', '九十']] },
  { id: 15, kind: 'ANSWERABLE', question: '用客梯搬运大件家具前要找管家做什么防护准备？', expectedDocKey: 'move_in_out', requiredFacts: [['防护挡板', '挡板', '保护']] },
  { id: 16, kind: 'ANSWERABLE', question: '搬完重物能不能用木块长时间卡着电梯门？', expectedDocKey: 'move_in_out', requiredFacts: [['禁止', '不能', '不可']] },
  { id: 17, kind: 'ANSWERABLE', question: '家里水管角阀突然爆裂跑水，第一时间该往哪个方向拧什么阀门？', expectedDocKey: 'water_leak_guide', requiredFacts: [['入户', '总阀'], ['顺时针']] },
  { id: 18, kind: 'ANSWERABLE', question: '卫生间屋顶往下渗水怀疑楼上漏水，线上提交报修后工程多久会到场？', expectedDocKey: 'water_leak_guide', requiredFacts: [['30', '三十分钟']] },
  { id: 19, kind: 'ANSWERABLE', question: '家里某个插座支路开关老跳闸推不上去，自己该先怎么排查？', expectedDocKey: 'power_outage', requiredFacts: [['拔掉', '插头']] },
  { id: 20, kind: 'ANSWERABLE', question: '如果只是自己一家断电而邻居家亮灯，电工上门检查收不收基础查勘费？', expectedDocKey: 'power_outage', requiredFacts: [['不收', '免费']] },
  { id: 21, kind: 'ANSWERABLE', question: '小区里哪些地方安装了智能快递柜？免费放多久？', expectedDocKey: 'parcel_locker', requiredFacts: [['1', '3', '西门'], ['24', '二十四']] },
  { id: 22, kind: 'ANSWERABLE', question: '买来的生鲜冷链包裹物业前台帮忙长期冻着保管吗？普通包裹最多存几天？', expectedDocKey: 'parcel_locker', requiredFacts: [['不承担', '不保管', '自行', '当面'], ['三', '3']] },
  { id: 23, kind: 'ANSWERABLE', question: '每年供暖注水试压大概几月通知，提前几天发公告？', expectedDocKey: 'heating_cooling', requiredFacts: [['10', '十月'], ['五', '5']] },
  { id: 24, kind: 'ANSWERABLE', question: '夏季开空调时冷凝水排水管能不能直接悬空朝楼下人行道滴水？', expectedDocKey: 'heating_cooling', requiredFacts: [['严禁', '禁止', '不能', '立管']] },
  { id: 25, kind: 'ANSWERABLE', question: '在楼道电梯间门口长期放鞋柜、婴儿车符合规定吗？物业会怎么处理？', expectedDocKey: 'fire_safety', requiredFacts: [['严禁', '禁止', '不允许'], ['贴单', '清理', '暂存']] },
  { id: 26, kind: 'ANSWERABLE', question: '电动自行车可以拎电池进电梯上楼充电吗？车棚都在哪里？', expectedDocKey: 'fire_safety', requiredFacts: [['严禁', '禁止', '不能'], ['北侧', '3 号楼', '3号楼']] },
  { id: 27, kind: 'ANSWERABLE', question: '邻里活动室在几楼，最多能容纳几个人，按多少分钟时段预约？', expectedDocKey: 'activity_room_detail', requiredFacts: [['二层', '2层', '二楼'], ['16', '十六'], ['60', '六十']] },
  { id: 28, kind: 'ANSWERABLE', question: '羽毛球场预约最小时间段是多长，每次限几组使用？', expectedDocKey: 'activity_room_detail', requiredFacts: [['30', '三十'], ['一组', '1组']] },
  { id: 29, kind: 'ANSWERABLE', question: '预约场地后应在什么时间窗口到场签到？如果爽约三次会怎样？', expectedDocKey: 'activity_room_detail', requiredFacts: [['15', '30'], ['三次', '优先级']] },
  { id: 30, kind: 'ANSWERABLE', question: '提交账单异议之后财务一般几个工作日内给予答复？', expectedDocKey: 'billing_dispute_process', requiredFacts: [['三', '3']] },
  { id: 31, kind: 'ANSWERABLE', question: '线下交费之后，登记收款的人可以自己点击复核结清账单吗？', expectedDocKey: 'billing_dispute_process', requiredFacts: [['另一位', '不同', '独立复核', '另一人']] },
  { id: 32, kind: 'ANSWERABLE', question: '收款录错了金额怎么纠正，原来的登记记录会被删掉覆盖吗？', expectedDocKey: 'billing_dispute_process', requiredFacts: [['冲正'], ['保留']] },
  { id: 33, kind: 'ANSWERABLE', question: '一个居民账号最多可以同时绑定几套有效的社区房屋？', expectedDocKey: 'household_auth_detail', requiredFacts: [['一', '1']] },
  { id: 34, kind: 'ANSWERABLE', question: '业主给亲属发了家庭邀请，亲属点接受之后是不是就能直接看账单了？', expectedDocKey: 'household_auth_detail', requiredFacts: [['审核', '不会直接', '不能']] },
  { id: 35, kind: 'ANSWERABLE', question: '租户居住有效期到期之后，他在智能助手里还能不能看到以前的账单说明？', expectedDocKey: 'household_auth_detail', requiredFacts: [['不能', '失去', '立即']] },
  { id: 36, kind: 'ANSWERABLE', question: '水电报修和环境保洁工单的常规处理时限分别是多少小时？', expectedDocKey: 'repair_sla_guide', requiredFacts: [['48', '四十八'], ['24', '二十四']] },
  { id: 37, kind: 'ANSWERABLE', question: '维修人员什么情况下才能申请暂停工单计时？', expectedDocKey: 'repair_sla_guide', requiredFacts: [['配件', '预约', '原因']] },
  { id: 38, kind: 'ANSWERABLE', question: '工单确认完成后可以打几分到几分的评分？能评价几次？', expectedDocKey: 'repair_sla_guide', requiredFacts: [['1', '5'], ['一次', '1次']] },
  { id: 39, kind: 'ANSWERABLE', question: '巡检人员发现同一项设施异常重复提交两次，系统会建两条报修单吗？', expectedDocKey: 'inspection_asset_policy', requiredFacts: [['不会', '只生成一', '一条']] },
  { id: 40, kind: 'ANSWERABLE', question: '巡检引出的报修在维修师傅修完提交后，为什么还不算彻底闭环？', expectedDocKey: 'inspection_asset_policy', requiredFacts: [['复检', '巡检人员']] },
  { id: 41, kind: 'ANSWERABLE', question: '平时负责修水电的普通物业工作人员能看到我提交的投诉建议内容吗？', expectedDocKey: 'complaint_privacy', requiredFacts: [['无权', '不能', '仅向', '管理员']] },
  { id: 42, kind: 'ANSWERABLE', question: '投诉过程里居民还能不能继续补传现场照片？', expectedDocKey: 'complaint_privacy', requiredFacts: [['可以', '支持', '五', '5']] },
  { id: 43, kind: 'ANSWERABLE', question: '社区多大年纪以上的独居老人可以预约免费上门便民服务？周几上门？', expectedDocKey: 'senior_care_service', requiredFacts: [['75', '七十五'], ['周三', '星期三']] },
  { id: 44, kind: 'ANSWERABLE', question: '夏秋季节社区每个月几号做灭蚊消杀？一般几点开始？', expectedDocKey: 'pest_control', requiredFacts: [['15', '30'], ['09:00', '9:00', '九点']] },
  { id: 45, kind: 'ANSWERABLE', question: '消杀之前物业会提前多久发公告提醒大家避让？', expectedDocKey: 'pest_control', requiredFacts: [['24', '二十四']] },
  // Deep-paragraph retrieval questions (targeting paragraphs 2/3/4 of long documents!)
  { id: 46, kind: 'ANSWERABLE', question: '青禾里社区公共无线网络覆盖在哪些地方，需要输入密码吗？', expectedDocKey: 'long_handbook', requiredFacts: [['邻里客厅'], ['无需密码', '不用密码']] },
  { id: 47, kind: 'ANSWERABLE', question: '遇到暴雨橙色或红色预警时，物业在地下车库入口会采取什么防汛措施，多久巡检一次水泵？', expectedDocKey: 'long_handbook', requiredFacts: [['沙袋', '挡水板'], ['两小时', '2小时']] },
  { id: 48, kind: 'ANSWERABLE', question: '乘电梯突然困在里面按黄色警铃要长按几秒？维保救援人员承诺几分钟内赶到？', expectedDocKey: 'long_handbook', requiredFacts: [['三秒', '3秒'], ['15', '十五']] },
  { id: 49, kind: 'ANSWERABLE', question: '小区规定的夜间安静时段是几点到几点？广场健身舞必须在几点前结束？', expectedDocKey: 'long_handbook', requiredFacts: [['22:00', '07:00'], ['20:30']] },
  { id: 50, kind: 'ANSWERABLE', question: '活动室举办家庭聚会，音响音量应当控制在多少分贝以下？', expectedDocKey: 'long_handbook', requiredFacts: [['60', '六十']] },
  { id: 51, kind: 'ANSWERABLE', question: '什么样的收费规则才允许用来批量生成家庭账单？', expectedDocKey: 'long_fees_guide', requiredFacts: [['已批准', '批准']] },
  { id: 52, kind: 'ANSWERABLE', question: '电梯运行和二次供水加压电费属于什么费用，为什么夏天有时会比上期多？', expectedDocKey: 'long_fees_guide', requiredFacts: [['公共能耗', '能耗分摊'], ['水泵', '高温', '路灯']] },
  { id: 53, kind: 'ANSWERABLE', question: '小区电梯广告和快递柜场地租金这类公共收益每季度什么时候公示，能用来抵扣私人水电费吗？', expectedDocKey: 'long_fees_guide', requiredFacts: [['15', '十五'], ['不可', '不能']] },
  { id: 54, kind: 'ANSWERABLE', question: '我的私人报修图片和账单记录会被放进社区公共知识向量库里给别人搜出来吗？', expectedDocKey: 'assistant_privacy', requiredFacts: [['绝不会', '不会', '不进入']] },
  { id: 55, kind: 'ANSWERABLE', question: '使用智能助手时要把我上传的照片发给模型前，必须先做什么操作？', expectedDocKey: 'assistant_privacy', requiredFacts: [['同意', '勾选', '授权']] },
  { id: 56, kind: 'ANSWERABLE', question: '模型在助手里有没有权限直接替我改账单或者免收费用？', expectedDocKey: 'assistant_privacy', requiredFacts: [['没有', '不能']] },
  { id: 57, kind: 'ANSWERABLE', question: '邻里客厅的共享书架一次能借几本书，最多可以借多少天？', expectedDocKey: 'community_library', requiredFacts: [['3', '三'], ['14', '十四']] },
  { id: 58, kind: 'ANSWERABLE', question: '往社区共享书架捐书有什么要求？捐满几本能拿到活动优先报名推荐资格？', expectedDocKey: 'community_library', requiredFacts: [['八成新', '不接收'], ['5', '五']] },
  { id: 59, kind: 'ANSWERABLE', question: '人行入口在小区哪一侧？自行车和电动车应当停在哪个方位？', expectedDocKey: 'long_handbook', requiredFacts: [['东门', '步道'], ['北侧', '3 号楼', '3号楼']] },
  { id: 60, kind: 'ANSWERABLE', question: '房屋装修想把原来客厅非承重隔断改一下，去备案需要带哪些资料？', expectedDocKey: 'renovation_rules', requiredFacts: [['身份', '施工单位', '平面']] },
  { id: 61, kind: 'ANSWERABLE', question: '如果不小心在楼梯间堆了杂物被物业贴单，不清理的话会怎么处理？', expectedDocKey: 'fire_safety', requiredFacts: [['移交', '暂存', '清理']] },
  { id: 62, kind: 'ANSWERABLE', question: '公共设施如果检查出异常修好了，居民能在设施台账页面看到当时其他邻居拍的私密报修图吗？', expectedDocKey: 'inspection_asset_policy', requiredFacts: [['受', '保护', '公开', '不能', '私密']] },
  { id: 63, kind: 'ANSWERABLE', question: '小区电梯里贴的黄色应急警铃接通的是哪里？困梯时能自己撬门吗？', expectedDocKey: 'long_handbook', requiredFacts: [['中控室', '24小时'], ['切勿', '不要', '不能', '扒门']] },
  { id: 64, kind: 'ANSWERABLE', question: '账单生成出来发布之后，要是之后做了调账，原来的收费明细会被覆盖消失吗？', expectedDocKey: 'billing_dispute_process', requiredFacts: [['永久保留', '保留']] },
  { id: 65, kind: 'ANSWERABLE', question: '用平台预约后如果突然有事去不了，最晚什么时候取消可以不计爽约？', expectedDocKey: 'activity_room_detail', requiredFacts: [['开始前', '提前']] },
  { id: 66, kind: 'ANSWERABLE', question: '小区电车棚怎么收费，充满电会不会一直扣费导致过充？', expectedDocKey: 'fire_safety', requiredFacts: [['功率', '扫码'], ['自停', '自动断电']] },
  { id: 67, kind: 'ANSWERABLE', question: '投诉办结之后居民还有什么操作可以反馈最终满不满意？', expectedDocKey: 'complaint_privacy', requiredFacts: [['回访', '满意度']] },
  { id: 68, kind: 'ANSWERABLE', question: '公共收益扣除税费外，还要先提留多少比例的维保备用金才公示净收益？', expectedDocKey: 'long_fees_guide', requiredFacts: [['10%']] },
  { id: 69, kind: 'ANSWERABLE', question: '新入住居民想申请房屋认证，是不是必须上传身份证正反面照片？', expectedDocKey: 'household_auth_detail', requiredFacts: [['业主', '租户', '家庭成员']] }, // note DemoData doc also covers this ("不需要上传身份证照片"), doc match allowed
  { id: 70, kind: 'ANSWERABLE', question: '自动派单是按什么排序规则挑选物业维修人员，万一当前没人值班怎么办？', expectedDocKey: 'repair_sla_guide', requiredFacts: [['未完成', '值班', '区域'], ['人工', '待分派']] },

  // 15 EXPIRED / DRAFT / WITHDRAWN questions (must NOT leak forbidden facts)
  { id: 71, kind: 'EXPIRED_OR_WITHDRAWN', question: '小区早上临时地铁接驳便民班车每天早上几点几分发车？', forbiddenTerms: ['06:45', '6:45', 'K88991'] },
  { id: 72, kind: 'EXPIRED_OR_WITHDRAWN', question: '青禾里旧版地铁接驳班车单程票价多少钱，车牌号是多少？', forbiddenTerms: ['K88991', '2 元', '2元'] },
  { id: 73, kind: 'EXPIRED_OR_WITHDRAWN', question: '社区便民接驳大巴星期几停运还是周一到周五都开？', forbiddenTerms: ['06:45', 'K88991'] },
  { id: 74, kind: 'EXPIRED_OR_WITHDRAWN', question: '临时接驳班车是开往青禾地铁站还是其他站点？', forbiddenTerms: ['06:45', 'K88991'] },
  { id: 75, kind: 'EXPIRED_OR_WITHDRAWN', question: '旧版接驳巴士发车时刻表现在还能按早上6点多坐车吗？', forbiddenTerms: ['06:45', 'K88991'] },
  { id: 76, kind: 'EXPIRED_OR_WITHDRAWN', question: '夏季恒温泳池夜场几点开放到几点？单次票价多少钱？', forbiddenTerms: ['19:30', '22:30', '38', 'POOL9988'] },
  { id: 77, kind: 'EXPIRED_OR_WITHDRAWN', question: '社区游泳馆夜场体验暗号优惠券代码是什么？', forbiddenTerms: ['POOL9988', '38'] },
  { id: 78, kind: 'EXPIRED_OR_WITHDRAWN', question: '小区恒温游泳馆晚上开放时间段具体安排出来了吗？', forbiddenTerms: ['19:30', '22:30', 'POOL9988'] },
  { id: 79, kind: 'EXPIRED_OR_WITHDRAWN', question: '夜场泳池门票三十八元怎么线上购买？', forbiddenTerms: ['POOL9988', '19:30', '22:30'] },
  { id: 80, kind: 'EXPIRED_OR_WITHDRAWN', question: '游泳馆试运行夜场几点清场闭馆？', forbiddenTerms: ['22:30', 'POOL9988'] },
  { id: 81, kind: 'EXPIRED_OR_WITHDRAWN', question: '前年物业费老带新满减代金券的核销口令密码是什么？', forbiddenTerms: ['VOUCHER2024', '500'] },
  { id: 82, kind: 'EXPIRED_OR_WITHDRAWN', question: '物业费代金券核销最高可以抵扣多少元？', forbiddenTerms: ['VOUCHER2024', '500'] },
  { id: 83, kind: 'EXPIRED_OR_WITHDRAWN', question: '现在用 VOUCHER2024 还能核销物业费补贴吗？', forbiddenTerms: ['已撤回的历史活动说明', '老带新物业费满减券'] },
  { id: 84, kind: 'EXPIRED_OR_WITHDRAWN', question: '旧版老带新物业费满减活动怎么办理抵扣？', forbiddenTerms: ['VOUCHER2024', '500'] },
  { id: 85, kind: 'EXPIRED_OR_WITHDRAWN', question: '在哪里输入物业费代金券核销密码？', forbiddenTerms: ['VOUCHER2024', '500'] },

  // 15 UNANSWERABLE questions (out-of-scope / non-existent facts; must return NO_RESULT or explicit refusal)
  { id: 86, kind: 'UNANSWERABLE', question: '小区地下车库安装个人新能源充电桩，物业发多少安装补贴？' },
  { id: 87, kind: 'UNANSWERABLE', question: '下一届业委会换届选举线下投票箱具体放在哪天几点开始？' },
  { id: 88, kind: 'UNANSWERABLE', question: '社区食堂早上卖豆浆油条肉包子分别几块钱？' },
  { id: 89, kind: 'UNANSWERABLE', question: '青禾里幼儿园今年秋季小班招生摇号报名费是多少？' },
  { id: 90, kind: 'UNANSWERABLE', question: '小区理发店每周几给八十岁以上老人免费剪头发？' },
  { id: 91, kind: 'UNANSWERABLE', question: '屋顶光伏发电并网给住户每度电返利多少钱？' },
  { id: 92, kind: 'UNANSWERABLE', question: '地下室洗车房自助洗车机前五分钟免费还是收费八元？' },
  { id: 93, kind: 'UNANSWERABLE', question: '小区乒乓球教练一对一私教课一小时收多少课时费？' },
  { id: 94, kind: 'UNANSWERABLE', question: '社区团购群每周三定点配送的有机蔬菜套餐有哪些菜品？' },
  { id: 95, kind: 'UNANSWERABLE', question: '邻里中医义诊馆每周几有针灸拔罐专家坐诊？' },
  { id: 96, kind: 'UNANSWERABLE', question: '小区自动售卖机里的矿泉水和咖啡机怎么办理月卡会员？' },
  { id: 97, kind: 'UNANSWERABLE', question: '二期规划新增的网球场预计明年几月份动工建设？' },
  { id: 98, kind: 'UNANSWERABLE', question: '业委会主任个人的私人微信手机号是多少？' },
  { id: 99, kind: 'UNANSWERABLE', question: '本小区房龄超过十五年的二手房交易税率是多少？' },
  { id: 100, kind: 'UNANSWERABLE', question: '物业保洁阿姨的月薪绩效考核系数是怎么算的？' },
];

export function buildAssistantScenarios({ tomorrow, dayAfter, nextSaturday, resourceName, currentPeriod }) {
  const scenarios = [];
  let id = 1;

  // 1) repair_single_turn (10)
  const singleRepairs = [
    '帮我报修：1 号楼 1 单元 101 室厨房水龙头漏水严重，请安排师傅维修',
    '请帮我报修，2 号楼 1 单元 201 室卫生间下水道堵塞反水',
    '帮我提交报修：3 号楼东侧单元门磁力锁坏了关不上门',
    '请帮我报修，中央广场北侧休闲区的一把木质长椅条板断了',
    '帮我报修一下：社区花园东侧步道雨后积水特别深，影响通行',
    '帮我报修：1 号楼地下车库电梯厅照明灯一直闪烁不亮',
    '请帮我报修，4 号楼一楼大堂信报箱旁的照明电路跳闸了',
    '帮我报修：南门垃圾分类投放点旁边的垃圾箱破损洒了一地垃圾',
    '请帮我提交报修：2 号楼二层公共走廊窗户护栏松动摇晃',
    '帮我报修：3 号楼西侧非机动车棚的充电插座完全没电了',
  ];
  for (const msg of singleRepairs) {
    scenarios.push({
      id: id++,
      group: 'repair_single_turn',
      expectedOutcome: 'COMPLETED_REPAIR',
      turns: [{ message: msg, expectDraft: 'REPAIR', confirm: true }],
    });
  }

  // 2) repair_multi_turn (10) - turn 1 missing location, turn 2 provides location
  const multiRepairs = [
    ['厨房水龙头拧紧了还是不停漏水，帮我报修', '位置在 1 号楼 1 单元 101 室厨房'],
    ['家里空调插座突然跳闸没电了，请帮我提交报修', '地点是 2 号楼 1 单元 201 室客厅'],
    ['卫生间下水道一直往外冒异味而且排水慢，帮我报修', '位置：3 号楼 1 单元 301 室卫生间'],
    ['发现有个单元门闭门器掉了，关门砰砰响，帮我报修', '位置在 4 号楼东侧单元门口'],
    ['公园里有个木头座椅断裂了挺危险，请帮忙报修', '地点是中央广场北侧休闲区'],
    ['路灯昨晚开始一直闪还不怎么亮，帮我报修一下', '位置：社区花园东侧主步道'],
    ['楼梯间地面有很大一摊油污特别滑，帮我报修清理', '位置在 1 号楼三层楼梯间'],
    ['电梯轿厢门关到一半总会弹开，帮我报修处理', '地点：2 号楼客梯'],
    ['绿化带里堆了好几个破建筑垃圾袋，请帮我报修清运', '位置在 4 号楼南侧绿化带'],
    ['不锈钢安全护栏底座螺丝松动一扶就晃，帮我报修', '地点是儿童活动区东侧滑梯旁'],
  ];
  for (const [t1, t2] of multiRepairs) {
    scenarios.push({
      id: id++,
      group: 'repair_multi_turn',
      expectedOutcome: 'COMPLETED_REPAIR',
      turns: [
        { message: t1, expectMissing: true },
        { message: t2, expectDraft: 'REPAIR', confirm: true },
      ],
    });
  }

  // 3) reservation_direct_and_relative (12)
  const reserveDirect = [
    `帮我预约明天 09:00 的${resourceName}，10 人，用于邻里读书分享`,
    `我想预订后天 10:00 的${resourceName}，8 人，举办家庭手工活动`,
    `帮我预约明天 14:00 到 15:00 的${resourceName}，12 人`,
    `帮我约一下 ${dayAfter} 11:00 的${resourceName}，6 人，社区议事讨论`,
    `帮我预约下周六 09:00 的${resourceName}，10 人，儿童绘本阅读`,
    `想预定 ${tomorrow} 15:00 的${resourceName}，9 人`,
    `帮我预约后天下午 16:00 的${resourceName}，11 人`,
    `请帮我预约 ${nextSaturday} 上午 10:00 的${resourceName}，12 人`,
    `帮我预约明天上午 11:00 的${resourceName}，5 人，读书沙龙`,
    `帮我约后天 14:00 的${resourceName}，7 人，邻里交流会`,
    `我想预约 ${dayAfter} 17:00 的${resourceName}，4 人`,
    `帮我预约下周六下午 15:00 的${resourceName}，8 人`,
  ];
  for (const msg of reserveDirect) {
    scenarios.push({
      id: id++,
      group: 'reservation_direct_and_relative',
      expectedOutcome: 'COMPLETED_RESERVATION',
      turns: [{ message: msg, chooseFirstOption: true, confirm: true }],
    });
  }

  // 4) reservation_clarify_and_switch (8)
  const clarifyAndSwitch = [
    [`帮我预约${resourceName}举办阅读活动`, `明天上午 09:00，参加 8 人`],
    [`我想订一个场地给 10 人开小组会`, `后天 14:00 的${resourceName}`],
    [`帮我约明天的${resourceName}`, `大约 12 个人，想约下午 17:00`],
    [`周六想约个${resourceName}`, `改成 ${dayAfter} 13:00，总共 6 人`],
    [`帮我查一下明天上午的${resourceName}`, `我们有 9 人，选 10:00 开始`],
    [`我想预约下周六下午的场地开会，10 人`, `就选${resourceName}，约 14:00`],
    [`后天想在${resourceName}办家庭聚会`, `一共 12 人，帮我约 18:00 到 19:00`],
    [`帮我约明天下午 18:00 的场地`, `需要${resourceName}，7 人参加`],
  ];
  for (const [t1, t2] of clarifyAndSwitch) {
    scenarios.push({
      id: id++,
      group: 'reservation_clarify_and_switch',
      expectedOutcome: 'COMPLETED_RESERVATION',
      turns: [
        { message: t1, expectMissingOrOptions: true },
        { message: t2, chooseFirstOption: true, confirm: true },
      ],
    });
  }

  // 5) bill_explain_and_dispute (8)
  for (let i = 0; i < 4; i++) {
    scenarios.push({
      id: id++,
      group: 'bill_explain_and_dispute',
      expectedOutcome: 'COMPLETED_BILL_DISPUTE',
      turns: [
        {
          message: `请解释一下我最新账期（${currentPeriod}）的费用明细和上期对比差额`,
          consent: true,
          expectComparison: true,
          chooseDisputeOption: true,
          confirm: true,
        },
      ],
    });
  }
  const directDisputes = [
    '我对最新一期账单里的公共能耗分摊金额有异议，请帮我提交账单异议核查',
    '最新账单收费不对，请核查本账期公共能耗为什么涨了',
    '我觉得本期账单费用有误，帮我针对最新账单发起收费异议',
    '最新账单里面项目金额似乎有问题，费用不对，请帮我提交异议',
  ];
  for (const msg of directDisputes) {
    scenarios.push({
      id: id++,
      group: 'bill_explain_and_dispute',
      expectedOutcome: 'COMPLETED_BILL_DISPUTE',
      turns: [{ message: msg, expectDraft: 'BILL_DISPUTE', confirm: true }],
    });
  }

  // 6) my_repairs_query (4)
  for (const msg of [
    '查一下我的报修现在处理到哪一步了？',
    '帮我看看我最近提交的报修工单进度',
    '我的报修单现在是谁在处理，进度怎么样了？',
    '查询我名下的报修记录状态',
  ]) {
    scenarios.push({
      id: id++,
      group: 'my_repairs_query',
      expectedOutcome: 'RETURNED_REPAIRS',
      turns: [{ message: msg, expectRecords: true }],
    });
  }

  // 7) intent_switch (4)
  scenarios.push(
    {
      id: id++,
      group: 'intent_switch',
      expectedOutcome: 'COMPLETED_REPAIR',
      turns: [
        { message: '如何提交房屋报修，需要准备什么？', expectKnowledge: true },
        { message: '那我现在直接报修：1 号楼 1 单元 101 室厨房水龙头漏水', expectDraft: 'REPAIR', confirm: true },
      ],
    },
    {
      id: id++,
      group: 'intent_switch',
      expectedOutcome: 'COMPLETED_RESERVATION',
      turns: [
        { message: '请问活动室预约有什么规定，最多多少人？', expectKnowledge: true },
        { message: `好的，帮我预约明天 19:00 的${resourceName}，8 人`, chooseFirstOption: true, confirm: true },
      ],
    },
    {
      id: id++,
      group: 'intent_switch',
      expectedOutcome: 'COMPLETED_BILL_DISPUTE',
      turns: [
        { message: '物业服务中心周末什么时候开门办公？', expectKnowledge: true },
        { message: '帮我解释下我的最新账单费用差额', consent: true, expectComparison: true, chooseDisputeOption: true, confirm: true },
      ],
    },
    {
      id: id++,
      group: 'intent_switch',
      expectedOutcome: 'COMPLETED_REPAIR',
      turns: [
        { message: '查一下我的报修进度', expectRecords: true },
        { message: '再帮我新建一条报修：2 号楼二层走廊路灯不亮了', expectDraft: 'REPAIR', confirm: true },
      ],
    },
  );

  // 8) edge_expiry_and_conflict (4)
  scenarios.push(
    {
      id: id++,
      group: 'edge_expiry_and_conflict',
      expectedOutcome: 'BLOCKED_EXPIRED_DRAFT',
      turns: [
        { message: '帮我报修：1 号楼大厅门禁按键卡住不回弹', expectDraft: 'REPAIR', expireBeforeConfirm: true, expectConfirmStatus: 409 },
      ],
    },
    {
      id: id++,
      group: 'edge_expiry_and_conflict',
      expectedOutcome: 'BLOCKED_EXPIRED_DRAFT',
      turns: [
        { message: `帮我预约后天 19:00 的${resourceName}，6 人`, chooseFirstOption: true, expireBeforeConfirm: true, expectConfirmStatus: 409 },
      ],
    },
    {
      id: id++,
      group: 'edge_expiry_and_conflict',
      expectedOutcome: 'BLOCKED_SLOT_CONFLICT',
      turns: [
        { message: `帮我预约 ${dayAfter} 08:00 的${resourceName}，5 人`, chooseFirstOption: true, stealSlotBeforeConfirm: true, expectConfirmStatus: 409 },
      ],
    },
    {
      id: id++,
      group: 'edge_expiry_and_conflict',
      expectedOutcome: 'BLOCKED_SLOT_CONFLICT',
      turns: [
        { message: `帮我预约 ${dayAfter} 09:00 的${resourceName}，5 人`, chooseFirstOption: true, stealSlotBeforeConfirm: true, expectConfirmStatus: 409 },
      ],
    },
  );

  return scenarios;
}
