function s(e){return e.map(t=>{if(t==null)return"";const n=String(t);return n.includes(",")||n.includes('"')||n.includes(`
`)?`"${n.replace(/"/g,'""')}"`:n}).join(",")}function u(e,t,n){const c="\uFEFF"+[s(t),...n.map(s)].join(`
`);i(e,c,"text/csv;charset=utf-8")}function l(e,t){const n=JSON.stringify(t,null,2);i(e,n,"application/json;charset=utf-8")}function i(e,t,n){const r=new Blob([t],{type:n}),c=URL.createObjectURL(r),o=document.createElement("a");o.href=c,o.download=e,document.body.appendChild(o),o.click(),document.body.removeChild(o),URL.revokeObjectURL(c)}export{l as a,u as e};
