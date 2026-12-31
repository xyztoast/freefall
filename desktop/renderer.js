const tabs=[...document.querySelectorAll(".tab")];
const pages=[...document.querySelectorAll(".page")];
const statusLabel=document.getElementById("status");
const workerLabel=document.getElementById("worker-label");
const message=document.getElementById("message");
const workerInput=document.getElementById("worker-url");
const codeInput=document.getElementById("pairing-code");
const activityList=document.getElementById("activity-list");
const settingsWorker=document.getElementById("settings-worker");
const settingsMessage=document.getElementById("settings-message");
let saveTimer;

function showMessage(text,target=message){target.textContent=text||""}
function setTab(index){
  tabs.forEach((tab,i)=>tab.setAttribute("aria-pressed",String(i===index)));
  pages.forEach((page,i)=>{
    if(i===index){page.hidden=false;page.classList.remove("page-enter");void page.offsetWidth;page.classList.add("page-enter")}
    else{page.hidden=true;page.classList.remove("page-enter")}
  });
}
tabs.forEach((tab,index)=>tab.addEventListener("click",()=>setTab(index)));

function renderActivity(entries=[]){
  activityList.replaceChildren();
  if(!entries.length){const empty=document.createElement("p");empty.className="muted";empty.textContent="No actions yet.";activityList.append(empty);return}
  for(const entry of entries){
    const row=document.createElement("div");row.className="activity-entry";
    const text=document.createElement("span");text.textContent=entry.text||"Activity";
    const time=document.createElement("time");time.className="activity-time";
    const date=new Date(entry.time);time.dateTime=entry.time;
    time.textContent=Number.isNaN(date.getTime())?"":date.toLocaleString();
    row.append(text,time);activityList.append(row);
  }
}
function render(state){
  statusLabel.textContent=state.status||"Disconnected";
  workerLabel.textContent=state.paired?"Worker: "+state.workerUrl:"This computer is not paired with a Worker.";
  settingsWorker.textContent=state.paired?"Worker: "+state.workerUrl:"No Worker paired.";
  codeInput.disabled=state.paired===true;
  document.getElementById("pair").disabled=state.paired===true;
  codeInput.placeholder=state.paired?"Already paired":"Pairing code";
  if(document.activeElement!==workerInput&&state.workerUrl)workerInput.value=state.workerUrl;
  document.querySelectorAll("[data-capability]").forEach(toggle=>{
    const capability=toggle.dataset.capability;
    toggle.checked=state.permissions?.[capability]===true;
    const label=document.getElementById("permission-"+capability);
    if(label)label.textContent=toggle.checked?"Always allow":"Off means Freefall asks you each time.";
  });
  document.getElementById("auto-connect").checked=state.autoConnect===true;
  if(document.activeElement!==document.getElementById("instructions"))document.getElementById("instructions").value=state.instructions||"";
  renderActivity(state.history||[]);
}
async function saveSettings(){
  const permissions={};
  document.querySelectorAll("[data-capability]").forEach(toggle=>permissions[toggle.dataset.capability]=toggle.checked);
  const saved=await window.freefall.saveSettings({
    permissions,autoConnect:document.getElementById("auto-connect").checked,
    instructions:document.getElementById("instructions").value
  });
  render(saved);return saved;
}
document.querySelectorAll("[data-capability],#auto-connect").forEach(toggle=>{
  toggle.addEventListener("change",async()=>{try{await saveSettings()}catch(error){showMessage(error.message,settingsMessage)}});
});
document.getElementById("instructions").addEventListener("input",()=>{
  clearTimeout(saveTimer);saveTimer=setTimeout(()=>saveSettings().catch(error=>showMessage(error.message,settingsMessage)),350);
});
document.getElementById("pair").addEventListener("click",async()=>{
  const button=document.getElementById("pair");button.disabled=true;showMessage("");
  try{
    const next=await window.freefall.pair({workerUrl:workerInput.value,code:codeInput.value});
    codeInput.value="";render(next);showMessage("Paired. Connecting...");
  }catch(error){showMessage(error.message||"Pairing failed.")}
  finally{button.disabled=false}
});
document.getElementById("connect").addEventListener("click",async()=>{
  try{render(await window.freefall.connect());showMessage("Connecting...")}catch(error){showMessage(error.message)}
});
document.getElementById("disconnect").addEventListener("click",async()=>{
  render(await window.freefall.disconnect());showMessage("Disconnected.");
});
document.getElementById("forget").addEventListener("click",async()=>{
  if(!window.confirm("Forget this Worker and remove the saved pairing token?"))return;
  try{render(await window.freefall.forget());workerInput.value="";showMessage("Worker forgotten.",settingsMessage);showMessage("")}
  catch(error){showMessage(error.message,settingsMessage)}
});
document.getElementById("save-settings").addEventListener("click",async()=>{
  try{render(await saveSettings());showMessage("Settings saved.",settingsMessage)}
  catch(error){showMessage(error.message,settingsMessage)}
});
window.freefall.onState(render);
window.freefall.onActivity(()=>window.freefall.getState().then(render));
window.freefall.getState().then(render).catch(error=>showMessage(error.message));
