// As cores vêm das variáveis do app; nas boas-vindas, que são sempre escuras, do próprio .bv.
const CASA = `
.cfg-casa{display:flex;flex-direction:column;gap:8px;min-width:0}
.cfg-casa p{margin:0}
.cfg-casa summary{cursor:pointer;min-height:32px}
.cfg-botoes{display:flex;flex-wrap:wrap;gap:8px}
.cfg-nota{font-size:13px;min-height:1.4em}
.cfg-nota:empty{min-height:0}
.cfg-dica{font-size:13px}
`;
export const CSS_CASA = CASA;

export const CSS_AJUSTES = `${CASA}
.cfg{display:flex;gap:28px;align-items:flex-start;color:var(--color-text);font-size:15px;line-height:1.45}
.cfg *{box-sizing:border-box}
.cfg nav{flex:0 0 190px;position:sticky;top:0;display:flex;flex-direction:column;gap:4px}
.cfg nav button{display:flex;align-items:center;gap:10px;min-height:44px;padding:0 12px;border:0;border-radius:10px;background:none;color:var(--color-text-secondary);font:inherit;text-align:left;cursor:pointer;white-space:nowrap}
.cfg nav button:hover{color:var(--color-text)}
.cfg nav button[aria-current]{background:var(--color-accent-subtle);color:var(--color-text);font-weight:600}
.cfg nav button[aria-current] svg{color:var(--color-accent)}
.cfg-corpo{flex:1;min-width:0}
.cfg section{padding:20px 24px;border:1px solid var(--color-border);border-radius:14px;background:var(--color-surface)}
.cfg section[hidden]{display:none}
.cfg h2{margin:0;font-size:20px;font-weight:600}
.cfg-dica,.cfg-nota{color:var(--color-text-secondary);margin:0}
.cfg section>.cfg-dica{margin-bottom:10px}
.cfg-erro{color:var(--color-error)!important}
.cfg-faixa{margin:0 0 12px;padding:12px 16px;border-radius:12px;border:1px solid var(--color-accent);background:var(--color-surface)}
.cfg-faixa.cfg-erro{border-color:var(--color-error)}
.cfg-linha{display:flex;flex-wrap:wrap;gap:8px 24px;align-items:center;justify-content:space-between;padding:14px 0;border-top:1px solid var(--color-border-subtle)}
.cfg-texto{flex:1 1 240px;min-width:0;display:flex;flex-direction:column;gap:2px;overflow-wrap:anywhere}
.cfg-texto b,.cfg-cartoes b,.cfg-casa label{font-weight:600}
.cfg-texto span,.cfg-texto small{font-size:13px;color:var(--color-text-secondary)}
.cfg-controle{flex:0 1 auto;min-width:0;max-width:100%;display:flex;flex-direction:column;align-items:flex-end;gap:6px}
.cfg-larga .cfg-controle{flex:1 1 280px;align-items:stretch}
.cfg input:not([type=radio],[type=checkbox],[type=range],[type=color],[type=file]),.cfg select{width:100%;min-width:0;min-height:44px;padding:0 12px;border:1px solid var(--color-border);border-radius:10px;background:var(--color-bg);color:var(--color-text);font:inherit}
.cfg option{background:var(--color-bg);color:var(--color-text)}
.cfg input[type=number]{width:96px}
.cfg input[type=range]{width:180px;max-width:100%;min-height:44px;accent-color:var(--color-accent)}
.cfg-form{display:flex;flex-wrap:wrap;gap:8px;align-items:center}
.cfg-form input{flex:1 1 140px}
.cfg-form input[type=number]{flex:0 0 96px}
.cfg-unidade{font-size:13px;color:var(--color-text-secondary)}
.cfg-corpo button:not(.cfg-chave,.relative,.px-3,.px-2),.cfg-arquivo{min-height:44px;padding:0 16px;border:1px solid var(--color-border);border-radius:10px;background:var(--color-bg);color:var(--color-text);font:inherit;cursor:pointer}
.cfg-corpo button:disabled{opacity:.6;cursor:default}
.cfg-corpo button.cfg-ir{background:var(--color-accent);border-color:var(--color-accent);color:var(--color-on-accent,#fff)}
.cfg-corpo button.cfg-perigo{color:var(--color-error);border-color:var(--color-error)}
.cfg-corpo button.cfg-certeza{outline:2px solid var(--color-error)}
.cfg-arquivo{display:inline-flex;align-items:center;position:relative}
.cfg-arquivo input{position:absolute;inset:0;opacity:0;cursor:pointer;width:100%}
.cfg :is(button,input,select,summary):focus-visible,.cfg-arquivo:focus-within{outline:2px solid var(--color-accent);outline-offset:2px}
.cfg-chave{display:flex;align-items:center;gap:10px;min-height:44px;padding:0;border:0;background:none;color:inherit;font:inherit;cursor:pointer}
.cfg-chave span{position:relative;width:46px;height:26px;border-radius:13px;background:var(--color-bg-tertiary);border:1px solid var(--color-text-tertiary);transition:background .15s}
.cfg-chave span::after{content:"";position:absolute;top:3px;left:3px;width:18px;height:18px;border-radius:50%;background:var(--color-text-secondary);transition:transform .15s}
.cfg-chave[aria-checked=true] span{background:var(--color-accent);border-color:var(--color-accent)}
.cfg-chave[aria-checked=true] span::after{transform:translateX(20px);background:var(--color-on-accent,#fff)}
.cfg-chave em{order:-1;font-style:normal;font-size:13px;color:var(--color-text-secondary)}
.cfg-aviso{display:flex;flex-wrap:wrap;gap:8px;justify-content:flex-end;max-width:420px;padding:12px 14px;border:1px solid var(--color-accent);border-radius:12px}
.cfg-aviso p{flex:1 1 100%;margin:0;font-size:14px}
.cfg-aviso ul{flex:1 1 100%;margin:0;overflow-wrap:anywhere}
.cfg-cartoes{margin:0 0 8px;padding:0;border:0;display:flex;flex-direction:column;gap:8px;min-width:0}
.cfg-cartoes legend{font-weight:600;padding:0;margin-bottom:8px}
.cfg-cartoes label{display:flex;gap:12px;align-items:flex-start;padding:12px 14px;border:1px solid var(--color-border);border-radius:12px;cursor:pointer}
.cfg-cartoes label:has(:disabled){cursor:default;border-style:dashed}
.cfg-cartoes .cfg-marcado{border-color:var(--color-accent);background:var(--color-accent-subtle)}
.cfg-cartoes input{margin-top:4px;accent-color:var(--color-accent)}
.cfg-cartoes span{min-width:0;font-size:14px;color:var(--color-text-secondary)}
.cfg-cartoes b{display:block;font-size:15px;color:var(--color-text)}
.cfg-sai{margin:0 0 12px;padding:4px 16px;border-radius:12px;background:var(--color-bg-secondary)}
.cfg-sai div{display:flex;flex-wrap:wrap;gap:2px 16px;padding:10px 0}
.cfg-sai div+div{border-top:1px solid var(--color-border-subtle)}
.cfg-sai dt{flex:0 0 130px;font-weight:600}
.cfg-sai dd{flex:1 1 200px;margin:0;font-size:14px;color:var(--color-text-secondary)}
.cfg-mais{margin-top:12px;border-top:1px solid var(--color-border-subtle)}
.cfg summary{cursor:pointer;min-height:44px;display:flex;align-items:center;font-weight:600}
.cfg summary::before{content:"▸";margin-right:8px;transition:transform .15s}
.cfg details[open]>summary::before{transform:rotate(90deg)}
.cfg ul.cfg-dica{padding-left:18px}
@media (max-width:1000px){
  .cfg{flex-direction:column;align-items:stretch;gap:14px}
  .cfg nav{position:static;flex:none;flex-direction:row;flex-wrap:wrap}
  .cfg nav button{border:1px solid var(--color-border);padding:0 10px}
}
@media (max-width:480px){
  .cfg section{padding:16px 14px}
  .cfg nav{display:grid;grid-template-columns:1fr 1fr}
  .cfg-controle{align-items:stretch;flex:1 1 100%}
  .cfg-chave{justify-content:space-between}
  .cfg-chave em{order:0}
}
@media (prefers-reduced-motion:reduce){.cfg *,.cfg *::before,.cfg *::after{transition:none!important}}
`;
