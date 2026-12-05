<?xml version="1.0" encoding="UTF-8"?>
<jmeterTestPlan version="1.2" properties="5.0" jmeter="5.6.3">
  <hashTree>
    <TestPlan guiclass="TestPlanGui" testclass="TestPlan" testname="План теста" enabled="true">
      <stringProp name="TestPlan.comments"></stringProp>
      <boolProp name="TestPlan.functional_mode">false</boolProp>
      <boolProp name="TestPlan.tearDown_on_shutdown">true</boolProp>
      <boolProp name="TestPlan.serialize_threadgroups">false</boolProp>
      <elementProp name="TestPlan.user_defined_variables" elementType="Arguments" guiclass="ArgumentsPanel" testclass="Arguments" enabled="true">
        <collectionProp name="Arguments.arguments"/>
      </elementProp>
      <stringProp name="TestPlan.user_define_classpath"></stringProp>
    </TestPlan>
    <hashTree>
    <ThreadGroup guiclass="ThreadGroupGui" testclass="ThreadGroup" testname="Пользователи" enabled="true">
      <stringProp name="ThreadGroup.num_threads">${threads}</stringProp>
      <stringProp name="ThreadGroup.ramp_time">${rampSeconds}</stringProp>
      <boolProp name="ThreadGroup.scheduler">false</boolProp>
      <stringProp name="ThreadGroup.duration"/>
      <stringProp name="ThreadGroup.delay"/>
      <elementProp name="ThreadGroup.main_controller" elementType="LoopController" guiclass="LoopControlPanel" testclass="LoopController" enabled="true">
        <boolProp name="LoopController.continue_forever">false</boolProp>
        <stringProp name="LoopController.loops">1</stringProp>
      </elementProp>
      <stringProp name="ThreadGroup.on_sample_error">continue</stringProp>
    </ThreadGroup>
    <hashTree>
<#list feeders as feeder>
      <CSVDataSet guiclass="TestBeanGUI" testclass="CSVDataSet" testname="${feeder.name?xml}" enabled="true">
        <stringProp name="filename">${feeder.name?xml}.csv</stringProp>
        <stringProp name="fileEncoding">UTF-8</stringProp>
        <stringProp name="variableNames">${feeder.name?xml}</stringProp>
        <boolProp name="ignoreFirstLine">false</boolProp>
        <boolProp name="recycle">true</boolProp>
        <boolProp name="stopThread">false</boolProp>
        <stringProp name="shareMode">shareMode.all</stringProp>
      </CSVDataSet>
      <hashTree/>
</#list>
      <#-- веса последовательностей назначаются заранее, по строке на поток: контроллер
         пропускной способности решает по каждой последовательности независимо и не
         даёт ровно одну цепочку на поток -->
      <CSVDataSet guiclass="TestBeanGUI" testclass="CSVDataSet" testname="Тип сессии" enabled="true">
        <stringProp name="filename">sessionType.csv</stringProp>
        <stringProp name="fileEncoding">UTF-8</stringProp>
        <stringProp name="variableNames">sessionType</stringProp>
        <boolProp name="ignoreFirstLine">false</boolProp>
        <boolProp name="recycle">true</boolProp>
        <boolProp name="stopThread">false</boolProp>
        <stringProp name="shareMode">shareMode.all</stringProp>
      </CSVDataSet>
      <hashTree/>
      <SwitchController guiclass="SwitchControllerGui" testclass="SwitchController" testname="Тип сессии" enabled="true">
        <stringProp name="SwitchController.value">${r"${sessionType}"}</stringProp>
      </SwitchController>
      <hashTree>
<#list sequences as sequence>
        <TransactionController guiclass="TransactionControllerGui" testclass="TransactionController" testname="${sequence.name?xml}" enabled="true">
          <boolProp name="TransactionController.includeTimers">false</boolProp>
          <boolProp name="TransactionController.parent">true</boolProp>
        </TransactionController>
        <hashTree>
  <#list sequence.steps as request>
          <HTTPSamplerProxy guiclass="HttpTestSampleGui" testclass="HTTPSamplerProxy" testname="${request.method} ${request.path?xml}" enabled="true">
            <elementProp name="HTTPsampler.Arguments" elementType="Arguments" guiclass="HTTPArgumentsPanel" testclass="Arguments" enabled="true">
              <collectionProp name="Arguments.arguments">
    <#list request.query as param>
                <elementProp name="${param.name?xml}" elementType="HTTPArgument">
                  <boolProp name="HTTPArgument.always_encode">false</boolProp>
                  <stringProp name="Argument.value">${param.value?xml}</stringProp>
                  <stringProp name="Argument.metadata">=</stringProp>
                  <boolProp name="HTTPArgument.use_equals">true</boolProp>
                  <stringProp name="Argument.name">${param.name?xml}</stringProp>
                </elementProp>
    </#list>
              </collectionProp>
            </elementProp>
            <stringProp name="HTTPSampler.domain">${host}</stringProp>
            <stringProp name="HTTPSampler.port">${port}</stringProp>
            <stringProp name="HTTPSampler.protocol">http</stringProp>
            <stringProp name="HTTPSampler.path">${request.path?xml}</stringProp>
            <stringProp name="HTTPSampler.method">${request.method?xml}</stringProp>
            <boolProp name="HTTPSampler.follow_redirects">true</boolProp>
            <boolProp name="HTTPSampler.auto_redirects">false</boolProp>
            <boolProp name="HTTPSampler.use_keepalive">true</boolProp>
            <boolProp name="HTTPSampler.DO_MULTIPART_POST">false</boolProp>
          </HTTPSamplerProxy>
    <#if request.extractions?size gt 0>
          <hashTree>
    <#list request.extractions as extraction>
            <JSONPostProcessor guiclass="JSONPostProcessorGui" testclass="JSONPostProcessor" testname="${extraction.variable?xml}" enabled="true">
              <stringProp name="JSONPostProcessor.referenceNames">${extraction.variable?xml}</stringProp>
              <stringProp name="JSONPostProcessor.jsonPathExprs">${extraction.jsonPath?xml}</stringProp>
              <stringProp name="JSONPostProcessor.match_numbers">1</stringProp>
              <stringProp name="JSONPostProcessor.defaultValues">NOT_FOUND</stringProp>
            </JSONPostProcessor>
            <hashTree/>
    </#list>
          </hashTree>
    <#else>
          <hashTree/>
    </#if>
  </#list>
        </hashTree>
</#list>
      </hashTree>
      <GaussianRandomTimer guiclass="GaussianRandomTimerGui" testclass="GaussianRandomTimer" testname="Пауза пользователя" enabled="true">
        <stringProp name="ConstantTimer.delay">${timerDelayMs}</stringProp>
        <stringProp name="RandomTimer.range">${timerDeviationMs?string("0.##")}</stringProp>
      </GaussianRandomTimer>
      <hashTree/>
      <HeaderManager guiclass="HeaderPanel" testclass="HeaderManager" testname="HTTP-заголовки" enabled="true">
        <collectionProp name="HeaderManager.headers">
          <elementProp name="" elementType="Header">
            <stringProp name="Header.name">Accept</stringProp>
            <stringProp name="Header.value">application/json</stringProp>
          </elementProp>
          <#-- план обязан метить сессии, как генератор стенда: идентификатор постоянен в пределах
             потока (поток живёт одну сессию), функции в заголовке вычисляются на каждый запрос -->
          <elementProp name="" elementType="Header">
            <stringProp name="Header.name">baggage</stringProp>
            <stringProp name="Header.value">session.id=${r"jmeter-${__threadNum()}"}</stringProp>
          </elementProp>
        </collectionProp>
      </HeaderManager>
      <hashTree/>
    </hashTree>
    </hashTree>
  </hashTree>
</jmeterTestPlan>
