const fs=require('fs');
const src=fs.readFileSync(process.argv[2],'utf8');
const a=src.indexOf('const feedTexts = [');
const b=src.indexOf('// Where post n came from');
const code=src.slice(a,b)+'\nreturn {feedTexts, feedAssessments}';
const r=new Function(code)();
console.log(JSON.stringify(r));
