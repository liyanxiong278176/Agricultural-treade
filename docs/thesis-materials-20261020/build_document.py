from pathlib import Path
import re, json, hashlib
from copy import deepcopy
from zipfile import ZipFile, ZIP_DEFLATED
from lxml import etree as E
from docx import Document
from docx.oxml import OxmlElement
from docx.oxml.ns import qn
from content import INTRO,TASK,REPORT1,REPORT2,OUTLINE,R,TASK_REFS,REPORT_REFS

ROOT=Path(__file__).parent
SRC=ROOT/'template.docx'
OUT=ROOT/'农场采摘产量核算系统_拟题审批表任务书开题报告.docx'
W='http://schemas.openxmlformats.org/wordprocessingml/2006/main'
NS={'w':W}
doc=Document(SRC)

def el(tag, **attrs):
    x=OxmlElement('w:'+tag)
    for k,v in attrs.items(): x.set(qn('w:'+k),str(v))
    return x

bookmark_id=5000
def bookmark(p,name):
    global bookmark_id
    bookmark_id+=1
    p.append(el('bookmarkStart',id=bookmark_id,name=name))
    return bookmark_id

def run(text,bold=False,sup=False):
    r=el('r'); pr=el('rPr'); pr.append(el('rFonts',ascii='Times New Roman',hAnsi='Times New Roman',eastAsia='宋体'))
    pr.append(el('color',val='000000'));pr.append(el('sz',val=21));pr.append(el('szCs',val=21))
    if bold:pr.append(el('b'))
    if sup:pr.append(el('vertAlign',val='superscript'))
    r.append(pr);t=el('t');t.set('{http://www.w3.org/XML/1998/namespace}space','preserve');t.text=text;r.append(t)
    return r

def paragraph(text,kind='body',prefix=None,refs=None):
    p=el('p');pr=el('pPr');p.append(pr)
    # Native line-based before/after spacing, 0.5 line each as requested.
    pr.append(el('spacing',before=105,after=105,beforeLines=50,afterLines=50,line=240,lineRule='auto'))
    pr.append(el('snapToGrid',val=0))
    pr.append(el('widowControl'))
    pr.append(el('jc',val='left'))
    ind=el('ind',left=0,right=0,firstLine=0)
    if kind=='body': ind=el('ind',firstLine=420,firstLineChars=200)
    elif kind=='ref': ind=el('ind',left=420,leftChars=200,hanging=420,hangingChars=200)
    pr.append(ind)
    if kind=='head':pr.append(el('keepLines'))
    pr.append(el('keepNext',val=0))
    if kind=='outline':pr.append(el('keepLines'))
    if prefix and refs:
        pos=0
        for m in re.finditer(r'\[(\d+)\]',text):
            p.append(run(text[pos:m.start()]))
            n=int(m.group(1)); key=refs[n-1]
            link=el('hyperlink',anchor=f'{prefix}_ref_{n:02}',history=1,tooltip=R[key][0])
            link.append(run(m.group(),sup=True));p.append(link);pos=m.end()
        p.append(run(text[pos:]))
    else:p.append(run(text,bold=kind=='head'))
    return p

def fill_cell(t,r,c,text,prefix=None,refs=None,outline=False):
    tc=doc.tables[t].cell(r,c)._tc
    for child in list(tc):
        if child.tag!=qn('w:tcPr'):tc.remove(child)
    for line in text.splitlines():
        if not line.strip():continue
        heading=(len(line)<65 and bool(re.match(r'^[一二三四五六七八九十]+、|^（[一二三四五六七八九十]+）|^\d+\.',line)))
        kind='outline' if outline else ('head' if heading else 'body')
        tc.append(paragraph(line,kind,prefix,refs))

def fill_refs(t,r,heading,prefix,refs):
    tc=doc.tables[t].cell(r,0)._tc
    for child in list(tc):
        if child.tag!=qn('w:tcPr'):tc.remove(child)
    tc.append(paragraph(heading,'head'))
    for i,key in enumerate(refs,1):
        p=paragraph(f'[{i}] {R[key][1]}','ref')
        bid=bookmark(p,f'{prefix}_ref_{i:02}')
        # Bookmark covers the complete entry and exists at the paragraph target.
        start=p[-1];p.remove(start);p.insert(1,start)
        p.append(el('bookmarkEnd',id=bid));tc.append(p)

fill_cell(0,4,1,INTRO)
fill_cell(1,4,0,'论文（设计）的主要任务与具体要求（有实验环节的要提出主要技术指标要求）\n'+TASK,'task',TASK_REFS)
fill_refs(1,6,'主要参考文献','task',TASK_REFS)
fill_cell(2,5,0,REPORT1,'proposal',REPORT_REFS)
fill_cell(2,6,0,REPORT2,'proposal',REPORT_REFS)
fill_cell(2,7,0,OUTLINE,outline=True)
fill_refs(2,9,'五、参考文献','proposal',REPORT_REFS)

# Sample approval text and handwriting are not user-authored approvals.
fill_cell(0,10,0,'系审核意见：\n\n系主任（签名）：\n年    月    日')
fill_cell(0,10,5,'二级学院审定意见：\n\n院长（签名）：\n年    月    日')
for c,label in [(0,'指导教师签名：'),(2,'负责人：'),(5,'负责人：'),(9,'学生签名：')]:
    fill_cell(1,8,c,label+'\n\n年    月    日')
fill_cell(2,10,0,'六、指导教师意见：\n\n指导教师签名：\n年    月    日')
fill_cell(2,11,0,'七、开题答辩小组意见：\n\n答辩小组组长签名：\n年    月    日')
fill_cell(2,12,0,'八、院答辩委员会审定意见\n\n答辩委员会主席签名：                  （二级学院盖章）\n年    月    日')

# Long template rows must be allowed to start on the same page as their header.
for ti,rows in [(0,[4]),(1,[4,5,6]),(2,[5,6,7,8,9])]:
    for ri in rows:
        tr=doc.tables[ti].rows[ri]._tr
        for x in tr.findall('.//w:cantSplit',NS):x.getparent().remove(x)
        tr.get_or_add_trPr().append(el('cantSplit',val=0))
        for tc in tr.findall('./w:tc',NS):
            tcpr=tc.find(qn('w:tcPr'))
            for x in tcpr.findall('w:vAlign',NS):tcpr.remove(x)
            tcpr.append(el('vAlign',val='top'))
# Keep each blank approval/signature block intact and keep the task signature labels with it.
for ti,rows in [(0,[10]),(1,[8]),(2,[10,11,12])]:
    for ri in rows:
        trpr=doc.tables[ti].rows[ri]._tr.get_or_add_trPr()
        if trpr.find(qn('w:cantSplit')) is None:trpr.append(el('cantSplit'))
for p in doc.tables[1].rows[7]._tr.findall('.//w:p',NS):
    pr=p.find(qn('w:pPr'))
    if pr is None:pr=el('pPr');p.insert(0,pr)
    pr.append(el('keepNext'))
for ti,ri in [(1,5),(2,8)]:
    for p in doc.tables[ti].rows[ri]._tr.findall('.//w:p',NS):
        pr=p.find(qn('w:pPr'))
        if pr is None:pr=el('pPr');p.insert(0,pr)
        pr.append(el('keepLines'))
signheight=doc.tables[1].rows[8]._tr.trPr.find(qn('w:trHeight'))
signheight.set(qn('w:val'),'1134')
doc.tables[0].cell(4,0)._tc.tcPr.find(qn('w:vAlign')).set(qn('w:val'),'center')
for ti,ri in [(1,4),(2,5),(2,6)]:
    for p in doc.tables[ti].cell(ri,0).paragraphs:
        if p.text in ['（二）国内外研究现状','3.研究述评','7.可用性检查与现场条件核对']:
            p._p.pPr.find(qn('w:keepNext')).set(qn('w:val'),'1')
            p._p.pPr.append(el('pageBreakBefore'))

# Preserve source tables, geometry, styles, personal fields and schedules.
root=doc._element
for x in list(root.iter()):
    if E.QName(x).localname in {'commentRangeStart','commentRangeEnd','commentReference'}:
        x.getparent().remove(x)
for color in root.findall('.//w:color',NS):
    color.set(qn('w:val'),'000000')
    for a in ['themeColor','themeTint','themeShade']:
        color.attrib.pop(qn('w:'+a),None)
for h in root.findall('.//w:highlight',NS):h.getparent().remove(h)

# Keep every package part byte-for-byte except explicit editable parts.
changes={'word/document.xml':E.tostring(root,encoding='UTF-8',xml_declaration=True,standalone=True)}
with ZipFile(SRC) as z:
    settings=E.fromstring(z.read('word/settings.xml'))
    for x in list(settings):
        if E.QName(x).localname in {'trackRevisions','doNotTrackMoves','doNotTrackFormatting'}:settings.remove(x)
    changes['word/settings.xml']=E.tostring(settings,encoding='UTF-8',xml_declaration=True,standalone=True)
    with ZipFile(OUT,'w',ZIP_DEFLATED) as out:
        for item in z.infolist():out.writestr(item,changes.get(item.filename,z.read(item.filename)))

def chars(s):return len(re.findall(r'[\u4e00-\u9fff]',s))
checks={'intro_chinese_chars':chars(INTRO),'task_chinese_chars':chars(TASK),
        'proposal_part1_chinese_chars':chars(REPORT1),'proposal_part2_chinese_chars':chars(REPORT2),
        'proposal_parts1_2_chinese_chars':chars(REPORT1+REPORT2),
        'task_references':len(TASK_REFS),'proposal_references':len(REPORT_REFS),
        'task_foreign_papers':sum(k in ['schulze','ammann','kassahun','poppe','map','orchard'] for k in TASK_REFS),
        'proposal_foreign_papers':sum(k in ['schulze','ammann','kassahun','poppe','map','orchard'] for k in REPORT_REFS)}
assert chars(INTRO)>=700 and chars(TASK)>=2000 and chars(REPORT1+REPORT2)>=4000
for text,refs in [(TASK,TASK_REFS),(REPORT1+REPORT2,REPORT_REFS)]:
    seen=list(dict.fromkeys(map(int,re.findall(r'\[(\d+)\]',text))))
    assert seen==list(range(1,len(refs)+1)),seen
links=root.findall('.//w:hyperlink',NS)
anchors={x.get(qn('w:name')) for x in root.findall('.//w:bookmarkStart',NS)}
assert all(x.get(qn('w:anchor')) in anchors and x.get(qn('w:tooltip')) for x in links)
assert not root.findall('.//w:commentReference',NS)
alltext=''.join(root.itertext())
for bad in ['文本文本','自习室','校园二手','敷尔佳','拟验证','等待开发','Sa-Token','MyBatis-Plus']:
    assert bad not in alltext,bad
checks['citation_links_with_title_tooltips']=len(links)
checks['all_citation_targets_exist']=True
checks['reference_first_citation_order_correct']=True
checks['sample_approval_ink_removed']=not bool(root.findall('.//w:drawing',NS) or root.findall('.//w:pict',NS))
with ZipFile(SRC) as a,ZipFile(OUT) as b:
    changed=[n for n in a.namelist() if a.read(n)!=b.read(n)]
    checks['changed_package_parts']=changed
    assert set(changed)<=set(changes)
checks['original_doc_sha256']=hashlib.sha256(Path('D:/Users/A2781/Desktop/1019更新（非官方）拟题审批表+任务书+开题报告——含参考样本和批注说明.doc').read_bytes()).hexdigest()
checks['final_docx_sha256']=hashlib.sha256(OUT.read_bytes()).hexdigest()
(ROOT/'document-checks.json').write_text(json.dumps(checks,ensure_ascii=False,indent=2),encoding='utf-8')
print(json.dumps(checks,ensure_ascii=False,indent=2))
print(OUT)
