from pathlib import Path
import urllib.request,concurrent.futures,json
from content import R
ROOT=Path(__file__).parent
DOIS=['10.1016/j.compag.2022.107133','10.1016/j.jrurstud.2021.12.008','10.3390/electronics11020239','10.3390/electronics12061485','10.3390/agronomy13102563','10.3390/horticulturae10010108']
def fetch(doi):
    try:
        with urllib.request.urlopen('https://api.crossref.org/works/'+doi,timeout=25) as response:
            m=json.load(response)['message']
        return {k:m.get(k) for k in ['DOI','title','author','published','container-title','volume','issue','page','article-number','URL']}
    except Exception as exc:return {'DOI':doi,'error':str(exc)}
with concurrent.futures.ThreadPoolExecutor(max_workers=6) as pool: results=list(pool.map(fetch,DOIS))
(ROOT/'crossref-verification.json').write_text(json.dumps(results,ensure_ascii=False,indent=2),encoding='utf-8')
for x in results:print(x.get('DOI'),x.get('title'),x.get('volume'),x.get('issue'),x.get('page'),x.get('error','OK'))
lines=['# 文献与内容核验记录','', '核验日期：2026-10-20。主要依据期刊原页、出版机构、作者所属机构资料及政府原文。正文提取来源的概括结论，不将其他研究实验数字移作本项目结果。','']
for key,(title,entry,url,year) in R.items():
    lines += [f'## {title}',f'- 书目：{entry}',f'- 核验来源：{url}',f'- 年份：{year}；'+('用户指定保留的2015版标准，作为近五年限制的明确例外。国家标准平台显示2026-07-01起被2025版替代，文稿仍遵照用户指定2015版格式。' if key=='standard' else '属于2022—2026近五个公历年范围。'),'']
lines += ['## 额外核对与资料边界','', '- 国外论文通过Crossref注册元数据二次核对，详见crossref-verification.json；部分出版社页面受到403/429访问限制，检索结果与作者机构存档用于交叉核对，并未据此声称阅读全文。', '- Ammann等论文：2022年正式刊载，DOI含2021为注册路径，不作为发表年份。机构全文：https://ira.agroscope.ch/it-ch/Cms/Einzelpublikation/Download?einzelpublikationId=51742', '- 地图论文作者机构关联全文：https://fruitmaps.org/static/documents/Research%20Articles/agronomy-13-02563-with-cover.pdf', '- 奶业论文作者机构：https://research.wur.nl/en/publications/dairy-farm-management-information-systems/', '- 教材出版日期2024-07-01，ISBN 9787302659556；出版社页中的2026印刷日期未误作首次出版年。', '- 计价、权限、离线及工资付款口径依据当前项目最新确认稿与核心源代码核对；没有沿用README早期段落中的独立月结、派工及旧权限。', '- 性能目标、样例数量和实验配置属于任务书验收条件；文稿不声称这些性能实验已经执行。', '- 未开展真实农场效率试验或收益测算，文稿未填入相关结果。安卓实机、目标设备证书、实体打印仍属未验证范围。', '- 未修改业务代码、业务规则和现有测试；按仓库要求额外执行完整回归，结果另见本轮回归报告。']
(ROOT/'文献与内容核验记录.md').write_text('\n'.join(lines),encoding='utf-8')
